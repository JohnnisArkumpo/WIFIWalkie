package wifiwalkie.core

import java.io.Closeable
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import wifiwalkie.core.morse.GroupMorse

/** What each app remembers between runs, stored its own way. */
interface WalkieSettings {
    var name: String
    var channel: Int
    var halfDuplex: Boolean
}

/** One peer as the apps show it. */
data class PeerView(
    val id: Int,
    val name: String,
    val pingMs: Int?,
    /** Their voice is playing. */
    val talking: Boolean,
    /** Their Morse key is down right now. */
    val keying: Boolean,
    /** Their current Morse message, cleared when they start again after a long pause. */
    val morse: String,
    /** They've sent some Morse since joining, so their history can be opened. */
    val hasMorseHistory: Boolean,
    /** Their beep is muted; their Morse is still shown. */
    val muted: Boolean,
)

/** Everything the apps show. */
data class WalkieState(
    val name: String,
    val channel: Int,
    val connected: Boolean,
    /** The Wi-Fi network's name, or null if unknown. */
    val networkName: String?,
    /** This device's join code for [channel], or null without an IPv4 address. */
    val joinCode: String?,
    /** The push-to-talk button sends Morse instead of voice. */
    val morseMode: Boolean,
    /** The push-to-talk button is held. */
    val pressing: Boolean,
    /** Like a real walkie: nothing incoming is heard while you transmit. */
    val halfDuplex: Boolean,
    val peers: List<PeerView>,
    /** Nobody has been on the channel for a while: suggest a join code. */
    val suggestJoinCode: Boolean,
    val error: String?,
)

/**
 * The whole walkie-talkie: the channel connection, the speaker and microphone,
 * Morse decoding and the beep. The apps draw [WalkieState] and pass button
 * presses here; they hold no logic of their own.
 *
 * Network work never runs on the caller's thread (Android forbids it on the UI
 * thread): each action is queued for a background thread. [onChange] is called
 * on background threads with each new state.
 */
class Walkie(
    private val settings: WalkieSettings,
    private val openSpeaker: () -> AudioOutput?,
    /** The Morse beep, on its own low-latency output; null for no beep. */
    private val openBeep: () -> BeepPlayer?,
    private val openMicrophone: () -> AudioInput,
    private val localIpv4: () -> Inet4Address?,
    private val networkName: () -> String?,
    private val openTransport: (channel: Int) -> Transport = { UdpTransport(it) },
    private val timing: SessionTiming = SessionTiming(),
    private val suggestJoinCodeAfterMs: Long = 5000,
) : Closeable {

    /** Called on a background thread whenever [state] changes. Must return quickly. */
    @Volatile var onChange: (WalkieState) -> Unit = {}

    // Actions run here in order; ticks and slow lookups each have their own thread.
    private val actions = Executors.newSingleThreadExecutor { Thread(it, "walkie").apply { isDaemon = true } }
    private val ticker = Executors.newSingleThreadScheduledExecutor { Thread(it, "walkie-tick").apply { isDaemon = true } }
    private val lookups = Executors.newSingleThreadScheduledExecutor { Thread(it, "walkie-lookup").apply { isDaemon = true } }

    private val morse = GroupMorse()
    @Volatile private var mixer: AudioMixer? = null
    @Volatile private var beep: BeepPlayer? = null
    private var pushToTalk: PushToTalk? = null

    // Guarded by `this`.
    private var name = Names.clean(settings.name)
    private var channel = settings.channel.takeIf(Channels::isValid) ?: Channels.FIRST
    private var halfDuplex = settings.halfDuplex
    private var session: Session? = null
    private var generation = 0   // which connection callbacks belong to; older ones are ignored
    private var peers = emptyList<PeerInfo>()
    private val talkingPeers = HashSet<Int>()
    private var morseMode = false
    private var pressing = false
    private var keying = false
    private var talking = false
    private var aloneSinceNanos: Long? = null
    private var network: String? = null
    private var ipv4: Inet4Address? = null
    private var error: String? = null
    private var published: WalkieState? = null

    val state: WalkieState get() = synchronized(this) { buildState() }

    /** Opens the speaker and starts the timers. It starts disconnected; [connect] joins the remembered channel. */
    fun start() {
        later {
            val speaker = try {
                openSpeaker()
            } catch (e: Exception) {
                null
            }
            if (speaker == null) {
                setError("No speaker: you won't hear voices or beeps.")
            } else {
                mixer = AudioMixer(speaker, onTalkingChanged = ::onTalkingChanged).also {
                    it.start()
                }
                beep = try {
                    openBeep()?.also { it.start() }
                } catch (e: Exception) {
                    null
                }
            }
        }
        ticker.scheduleWithFixedDelay({ runLogged(::tick) }, 0, TICK_MS, TimeUnit.MILLISECONDS)
        lookups.scheduleWithFixedDelay({ runLogged(::lookUpNetwork) }, 0, LOOKUP_MS, TimeUnit.MILLISECONDS)
    }

    fun connect() = later(::connectNow)

    /** Leaves the channel. Nobody is shown until [connect]. */
    fun disconnect() = later(::disconnectNow)

    /** Switches to [channel] at once if connected; otherwise only remembers it. */
    fun setChannel(channel: Int) {
        if (!Channels.isValid(channel)) return
        later {
            val reconnect = synchronized(this) {
                if (channel == this.channel) return@later
                this.channel = channel
                settings.channel = channel
                session != null
            }
            if (reconnect) {
                disconnectNow()
                connectNow()
            } else {
                publish()
            }
        }
    }

    fun rename(newName: String) {
        val clean = Names.clean(newName)
        if (clean.isEmpty()) return
        later {
            val current = synchronized(this) {
                name = clean
                settings.name = clean
                session
            }
            current?.setName(clean)
            publish()
        }
    }

    /**
     * Joins whoever made [code]: switches to its channel, connects, and says hello
     * to its address. Returns at once whether the code was valid.
     */
    fun join(code: String): JoinCode.Result {
        val result = JoinCode.decode(code)
        if (result is JoinCode.Result.Valid) {
            setChannel(result.channel)
            later {
                if (state.connected.not()) connectNow()
                synchronized(this) { session }?.join(InetSocketAddress(result.ipv4, Channels.PORT))
            }
        }
        return result
    }

    /** Switches the push-to-talk button between voice and Morse. */
    fun setMorseMode(on: Boolean) = later {
        press(false)
        synchronized(this) { morseMode = on }
        publish()
    }

    /** The push-to-talk button went down or up. */
    fun setPressed(down: Boolean) = later { press(down) }

    /** Half duplex: while you transmit (talking or keying), incoming voices and beeps are silent. */
    fun setHalfDuplex(on: Boolean) = later {
        synchronized(this) {
            halfDuplex = on
            settings.halfDuplex = on
        }
        updateListening()
        publish()
    }

    /** Mutes or unmutes [peerId]'s beep. Their Morse is still shown. */
    fun toggleMute(peerId: Int) = later {
        morse.setMuted(peerId, !morse.isMuted(peerId))
        updateListening()
        publish()
    }

    /** Everything [peerId] has sent in Morse, oldest first. */
    fun morseHistory(peerId: Int): List<String> = morse.history(peerId)

    /** Re-reads the network name, for example once Android grants permission to see it. */
    fun refreshNetwork() {
        try {
            lookups.execute { runLogged(::lookUpNetwork) }
        } catch (e: RejectedExecutionException) {
            // Closed.
        }
    }

    override fun close() {
        try {
            actions.submit { disconnectNow() }.get(2, TimeUnit.SECONDS)
        } catch (e: Exception) {
            // Closing anyway.
        }
        actions.shutdownNow()
        ticker.shutdownNow()
        lookups.shutdownNow()
        pushToTalk?.close()
        mixer?.close()
        beep?.close()
    }

    // ---- Actions (on the `walkie` thread) ----

    private fun connectNow() {
        val (channel, name, generation) = synchronized(this) {
            if (session != null) return
            generation++
            Triple(channel, name, generation)
        }
        val transport = try {
            openTransport(channel)
        } catch (e: IOException) {
            setError("Couldn't open port ${Channels.PORT}. Is another copy running? (${e.message})")
            return
        }
        val newSession = Session(transport, Events(generation), name, timing = timing)
        synchronized(this) {
            session = newSession
            peers = emptyList()
            aloneSinceNanos = System.nanoTime()
            error = null
        }
        newSession.start()
        publish()
    }

    private fun disconnectNow() {
        press(false)
        val old = synchronized(this) {
            generation++
            peers = emptyList()
            talkingPeers.clear()
            aloneSinceNanos = null
            session.also { session = null }
        }
        morse.retainPeers(emptySet())
        mixer?.retainPeers(emptySet())
        updateListening()
        // Says Bye and frees the port before any reconnect opens it again.
        old?.close()
        publish()
    }

    private fun press(down: Boolean) {
        val (current, inMorse) = synchronized(this) {
            if (down == pressing) return
            if (down && session == null) return
            session to morseMode
        }
        if (inMorse) {
            synchronized(this) {
                pressing = down
                keying = down
            }
            current?.setLocalSignal(down)
            updateListening()
        } else {
            val talk = if (down) microphone() ?: return else pushToTalk
            talk?.setTalking(down)
            synchronized(this) {
                pressing = down
                talking = down
            }
            updateListening()
        }
        publish()
    }

    /** Opens the microphone the first time Talk is pressed, sending through whichever connection is current. */
    private fun microphone(): PushToTalk? {
        pushToTalk?.let { return it }
        return try {
            PushToTalk(openMicrophone()) { pcm, flags -> synchronized(this) { session }?.sendAudio(pcm, flags) }
                .also { pushToTalk = it }
        } catch (e: Exception) {
            setError("Couldn't open the microphone: ${e.message}")
            null
        }
    }

    // ---- Events from the connection (on its threads) ----

    private inner class Events(private val generation: Int) : Session.Listener {
        private fun current() = synchronized(this@Walkie) { generation == this@Walkie.generation }

        override fun onPeersChanged(peers: List<PeerInfo>) {
            if (!current()) return
            val ids = peers.map { it.id }.toSet()
            synchronized(this@Walkie) {
                this@Walkie.peers = peers
                talkingPeers.retainAll(ids)
                aloneSinceNanos = if (peers.isEmpty()) aloneSinceNanos ?: System.nanoTime() else null
            }
            morse.retainPeers(ids)
            mixer?.retainPeers(ids)
            updateListening()
            publish()
        }

        override fun onPeerSignalChanged(peerId: Int, on: Boolean) {
            if (!current()) return
            morse.setSignal(peerId, on)
            updateListening()
            publish()
        }

        override fun onPeerAudio(peerId: Int, sequence: Int, flags: AudioFlags, pcm: ByteArray) {
            if (current()) mixer?.push(peerId, sequence, flags, pcm)
        }
    }

    private fun onTalkingChanged(peerId: Int, on: Boolean) {
        synchronized(this) { if (on) talkingPeers.add(peerId) else talkingPeers.remove(peerId) }
        publish()
    }

    // ---- Timers ----

    private fun tick() {
        if (morse.tick()) publish()
        publish()   // also notices when it's time to suggest a join code; only sends real changes
    }

    private fun lookUpNetwork() {
        val name = try {
            networkName()
        } catch (e: Exception) {
            null
        }
        val ip = try {
            localIpv4()
        } catch (e: Exception) {
            null
        }
        synchronized(this) {
            network = name
            ipv4 = ip
        }
        publish()
    }

    // ---- State ----

    /**
     * What you hear. In half duplex, nothing incoming (voices or beeps) while you
     * transmit, like a real walkie. Your own keying always beeps at full volume;
     * otherwise the beep is the share of unmuted peers keying.
     */
    private fun updateListening() {
        val (ownKey, deaf, ids) = synchronized(this) { Triple(keying, halfDuplex && pressing, peers.map { it.id }) }
        mixer?.muted = deaf
        beep?.volume = when {
            ownKey -> 1.0
            deaf -> 0.0
            else -> morse.beepVolume(ids)
        }
    }

    private fun setError(message: String) {
        synchronized(this) { error = message }
        publish()
    }

    /** Sends [onChange] the current state, if it changed. */
    private fun publish() {
        val changed = synchronized(this) {
            val next = buildState()
            if (next == published) null else next.also { published = it }
        }
        changed?.let { onChange(it) }
    }

    // Call while holding `this`.
    private fun buildState(): WalkieState {
        val connected = session != null
        val alone = aloneSinceNanos
        return WalkieState(
            name = name,
            channel = channel,
            connected = connected,
            networkName = network,
            joinCode = ipv4?.let { JoinCode.encode(it, channel) },
            morseMode = morseMode,
            pressing = pressing,
            halfDuplex = halfDuplex,
            peers = peers.sortedBy { it.name.lowercase() }.map { peer ->
                PeerView(
                    id = peer.id,
                    name = peer.name,
                    pingMs = peer.pingMs,
                    talking = peer.id in talkingPeers,
                    keying = morse.isKeying(peer.id),
                    morse = morse.text(peer.id),
                    hasMorseHistory = morse.history(peer.id).isNotEmpty(),
                    muted = morse.isMuted(peer.id),
                )
            },
            suggestJoinCode = connected && alone != null &&
                System.nanoTime() - alone >= TimeUnit.MILLISECONDS.toNanos(suggestJoinCodeAfterMs),
            error = error,
        )
    }

    private fun later(task: () -> Unit) {
        try {
            actions.execute { runLogged(task) }
        } catch (e: RejectedExecutionException) {
            // Closed.
        }
    }

    private fun runLogged(task: () -> Unit) {
        try {
            task()
        } catch (e: Exception) {
            System.err.println("Walkie: $e")
        }
    }

    private companion object {
        const val TICK_MS = 30L
        const val LOOKUP_MS = 5000L
    }
}
