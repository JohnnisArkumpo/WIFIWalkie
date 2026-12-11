package wifiwalkie.core

import java.io.Closeable
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * This device's place on a channel: finds the other peers, keeps the list of who's
 * here, and sends this device's Morse signal and audio to all of them.
 *
 * There's no leader. Every device runs the same rules (see docs/tasks/G-group-calls.md):
 * - A `Hello` with our name goes out every [SessionTiming.helloMs]. A peer counts as
 *   here once we hear any packet from it ourselves, and as gone after
 *   [SessionTiming.timeoutMs] of silence, or at once on its `Bye`.
 * - We tell each new peer, and everyone every [SessionTiming.gossipMs], which peers
 *   we hear (`Peers`). Those become candidates we say `Hello` to; they only join the
 *   list once they answer. Gossip never keeps anyone alive.
 * - A `Ping` to each peer every [SessionTiming.pingMs] measures the round trip.
 *
 * [sessionId] identifies this run of the program in every message it sends.
 */
class Session(
    private val transport: Transport,
    private val listener: Listener,
    name: String,
    val sessionId: Int = Random.nextInt(),
    private val timing: SessionTiming = SessionTiming(),
) : Closeable {

    /** Called on background threads. Implementations must return quickly. */
    interface Listener {
        /** The full list of peers, whenever someone joins, leaves, is renamed or has a new ping. */
        fun onPeersChanged(peers: List<PeerInfo>) {}

        fun onPeerSignalChanged(peerId: Int, on: Boolean) {}

        /** One frame of a peer's audio, in the order it arrived (which may not be [sequence] order). */
        fun onPeerAudio(peerId: Int, sequence: Int, flags: AudioFlags, pcm: ByteArray) {}
    }

    // All sending and timing runs on this one thread, so the send counters need no lock.
    private val worker = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "session").apply { isDaemon = true }
    }
    private var signalSequence = 0
    private var audioSequence = 0
    private var offRepeatsLeft = 0

    @Volatile private var localOn = false
    @Volatile private var localName = Names.clean(name)

    private class Peer(val id: Int, var address: InetSocketAddress) {
        var name = ""
        var lastHeardNanos = 0L
        var signalOn = false
        var signalSequence = 0
        var pingMs: Int? = null

        fun info() = PeerInfo(id, name, address, pingMs)
    }

    private class Candidate(val address: InetSocketAddress, val sinceNanos: Long)

    // All guarded by `this`.
    private val peers = LinkedHashMap<Int, Peer>()           // heard directly
    private val candidates = HashMap<Int, Candidate>()       // only heard of through gossip
    private val joinAddresses = LinkedHashSet<InetSocketAddress>()   // typed in; nobody has answered from them yet
    private val departedUntilNanos = HashMap<Int, Long>()    // said Bye; ignored until then

    fun start() {
        transport.start(::onMessage)
        every(timing.signalRepeatMs, 0, ::signalTick)
        every(timing.helloMs, 0, ::sendHello)
        every(timing.gossipMs, timing.gossipMs) { sendPeers(connectedAddresses()) }
        every(timing.pingMs, timing.pingMs, ::sendPing)
    }

    /** Runs [task] every [periodMs]. A failure is logged and doesn't stop the next run. */
    private fun every(periodMs: Long, initialMs: Long, task: () -> Unit) {
        worker.scheduleAtFixedRate({ runLogged(task) }, initialMs, periodMs, TimeUnit.MILLISECONDS)
    }

    /** Runs [task] on the worker thread soon, unless the session has closed. */
    private fun later(task: () -> Unit) {
        try {
            worker.execute { runLogged(task) }
        } catch (e: RejectedExecutionException) {
            // Closed.
        }
    }

    private fun runLogged(task: () -> Unit) {
        try {
            task()
        } catch (e: Exception) {
            System.err.println("Session: $e")
        }
    }

    /** Says hello to [address] every second until someone answers from it. For join codes and typed addresses. */
    fun join(address: InetSocketAddress) {
        synchronized(this) { joinAddresses.add(address) }
        later(::sendHello)
    }

    /** Changes the name everyone sees, telling them at once. */
    fun setName(name: String) {
        localName = Names.clean(name)
        later(::sendHello)
    }

    /** Call when the local Morse key goes down or up. */
    fun setLocalSignal(on: Boolean) {
        if (on == localOn) return
        localOn = on
        later {
            offRepeatsLeft = if (on) 0 else timing.signalOffRepeats
            sendSignal()
        }
    }

    /**
     * Sends one frame of audio to every peer. Call from any thread. [pcm] is copied,
     * so the caller may reuse its buffer.
     */
    fun sendAudio(pcm: ByteArray, flags: AudioFlags) {
        val frame = pcm.copyOf()
        later {
            audioSequence++
            transport.send(Message.AudioFrame(sessionId, audioSequence, flags, frame), connectedAddresses())
        }
    }

    // ---- Sending (on the worker thread) ----

    private fun sendSignal() {
        signalSequence++
        transport.send(Message.Signal(sessionId, signalSequence, localOn), connectedAddresses())
    }

    /** Repeats the Morse state while it's on, and a few times after, in case a packet was lost. */
    private fun signalTick() {
        checkTimeouts()
        if (localOn) {
            sendSignal()
        } else if (offRepeatsLeft > 0) {
            offRepeatsLeft--
            sendSignal()
        }
    }

    private fun sendHello() {
        val hello = Message.Hello(sessionId, localName)
        val targets = synchronized(this) {
            peers.values.map { it.address } + candidates.values.map { it.address } + joinAddresses
        }
        transport.send(hello, targets.distinct())
        transport.announce(hello)
    }

    private fun sendPeers(to: List<InetSocketAddress>) {
        val listed = synchronized(this) {
            peers.values.take(Message.MAX_PEERS_LISTED).map { PeerAddress(it.id, it.address) }
        }
        transport.send(Message.Peers(sessionId, listed), to)
    }

    private fun sendPing() {
        transport.send(Message.Ping(sessionId, System.nanoTime()), connectedAddresses())
    }

    private fun connectedAddresses(): List<InetSocketAddress> = synchronized(this) { peers.values.map { it.address } }

    // ---- Receiving (on the transport's thread) ----

    private fun onMessage(message: Message, from: InetSocketAddress) {
        val id = message.sessionId
        if (id == sessionId) return   // our own Hello, looped back by multicast
        val now = System.nanoTime()
        synchronized(this) {
            val departedUntil = departedUntilNanos[id]
            if (departedUntil != null) {
                if (now < departedUntil) return
                departedUntilNanos.remove(id)
            }
            joinAddresses.remove(from)

            if (message is Message.Bye) {
                candidates.remove(id)
                departedUntilNanos[id] = now + TimeUnit.MILLISECONDS.toNanos(timing.byeIgnoreMs)
                peers.remove(id)?.let(::removed)
                return
            }

            // Heard directly: this peer is here, at the address it sent from.
            candidates.remove(id)
            var peer = peers[id]
            val isNew = peer == null
            if (peer == null) {
                peer = Peer(id, from)
                peers[id] = peer
            }
            peer.lastHeardNanos = now
            var changed = isNew
            if (peer.address != from) {
                peer.address = from
                changed = true
            }

            when (message) {
                is Message.Hello -> if (peer.name != message.name) {
                    peer.name = message.name
                    changed = true
                }
                is Message.Signal -> {
                    // UDP can deliver packets late or out of order. Ignore any signal older than what we've already seen.
                    if (message.sequence > peer.signalSequence) {
                        peer.signalSequence = message.sequence
                        if (message.on != peer.signalOn) {
                            peer.signalOn = message.on
                            listener.onPeerSignalChanged(id, message.on)
                        }
                    }
                }
                is Message.AudioFrame -> listener.onPeerAudio(id, message.sequence, message.flags, message.pcm)
                is Message.Peers -> learnFromGossip(message.peers, now)
                is Message.Ping -> later { transport.send(Message.Pong(sessionId, message.timestamp), listOf(from)) }
                is Message.Pong -> {
                    val roundTripMs = TimeUnit.NANOSECONDS.toMillis(now - message.timestamp)
                    if (roundTripMs in 0..MAX_PLAUSIBLE_PING_MS) {
                        peer.pingMs = roundTripMs.toInt()
                        changed = true
                    }
                }
                is Message.Bye -> {}
            }

            if (isNew) {
                // Introduce ourselves and tell the newcomer who else is here, without waiting for the timers.
                later {
                    transport.send(Message.Hello(sessionId, localName), listOf(from))
                    sendPeers(listOf(from))
                }
            }
            if (changed) reportPeers()
        }
    }

    // Call while holding `this`.
    private fun learnFromGossip(listed: List<PeerAddress>, now: Long) {
        val fresh = ArrayList<InetSocketAddress>()
        for (entry in listed) {
            val id = entry.sessionId
            // Gossip never overrides what we hear ourselves, and never brings back someone who left.
            if (id == sessionId || id in peers || id in departedUntilNanos) continue
            if (id !in candidates) fresh.add(entry.address)
            candidates[id] = Candidate(entry.address, now)
        }
        if (fresh.isNotEmpty()) {
            later { transport.send(Message.Hello(sessionId, localName), fresh) }
        }
    }

    // ---- Timeouts (on the worker thread) ----

    private fun checkTimeouts() {
        val now = System.nanoTime()
        synchronized(this) {
            val timeout = TimeUnit.MILLISECONDS.toNanos(timing.timeoutMs)
            val silent = peers.values.filter { now - it.lastHeardNanos > timeout }
            for (peer in silent) {
                peers.remove(peer.id)
                removed(peer)
            }
            val candidateExpiry = TimeUnit.MILLISECONDS.toNanos(timing.candidateExpiryMs)
            candidates.values.removeIf { now - it.sinceNanos > candidateExpiry }
            departedUntilNanos.values.removeIf { now >= it }
        }
    }

    // Call while holding `this`, after taking the peer out of the list.
    private fun removed(peer: Peer) {
        if (peer.signalOn) listener.onPeerSignalChanged(peer.id, false)
        reportPeers()
    }

    // Call while holding `this`.
    private fun reportPeers() = listener.onPeersChanged(peers.values.map { it.info() })

    /** Says goodbye to everyone, so they drop us at once, and stops. */
    override fun close() {
        worker.shutdownNow()
        transport.send(Message.Bye(sessionId), connectedAddresses())
        transport.close()
    }

    private companion object {
        const val MAX_PLAUSIBLE_PING_MS = 60_000L
    }
}

/** A peer as the app shows it. [pingMs] is null until the first round trip is measured. */
data class PeerInfo(val id: Int, val name: String, val address: InetSocketAddress, val pingMs: Int?)

/** How often things happen. Tests shorten these. */
data class SessionTiming(
    val helloMs: Long = 1000,
    val timeoutMs: Long = 5000,
    val gossipMs: Long = 10_000,
    val pingMs: Long = 5000,
    val signalRepeatMs: Long = 100,
    /** How many times "off" is repeated after the Morse key is released. */
    val signalOffRepeats: Int = 5,
    val candidateExpiryMs: Long = 15_000,
    val byeIgnoreMs: Long = 5000,
)
