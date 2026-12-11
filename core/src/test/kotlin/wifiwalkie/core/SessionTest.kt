package wifiwalkie.core

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/** Runs several sessions against each other on this computer, with every timer shortened. */
class SessionTest {
    private val timing = SessionTiming(
        helloMs = 100, timeoutMs = 600, gossipMs = 300, pingMs = 150,
        signalRepeatMs = 50, candidateExpiryMs = 1000, byeIgnoreMs = 600,
    )
    private val opened = ArrayList<AutoCloseable>()

    @AfterTest
    fun closeAll() = opened.reversed().forEach { it.close() }

    @Test
    fun `two peers find each other by address and learn names`() {
        val a = node("Alice")
        val b = node("Bob")
        b.session.join(a.address)
        eventually { a.names() == setOf("Bob") && b.names() == setOf("Alice") }
    }

    @Test
    fun `everyone finds everyone by joining one peer`() {
        val a = node("Alice")
        val others = listOf(node("Bob"), node("Carol"), node("Dave"))
        for (other in others) other.session.join(a.address)
        val everyone = listOf(a) + others
        val names = everyone.map { it.name }.toSet()
        eventually { everyone.all { it.names() == names - it.name } }
    }

    @Test
    fun `signal goes on and off`() {
        val (a, b) = pair()
        a.session.setLocalSignal(true)
        assertEquals("on ${a.id}", b.events.next())
        a.session.setLocalSignal(false)
        assertEquals("off ${a.id}", b.events.next())
    }

    @Test
    fun `audio arrives with its flags`() {
        val (a, b) = pair()
        a.session.sendAudio(ByteArray(640) { 1 }, AudioFlags.START_FRAME)
        a.session.sendAudio(ByteArray(640) { 2 }, AudioFlags.MIDDLE_FRAME)
        a.session.sendAudio(ByteArray(0), AudioFlags.END_FRAME)
        // UDP on loopback keeps order in practice, and the session sends from one thread.
        assertEquals("audio ${a.id} #1 start 640x1", b.events.next())
        assertEquals("audio ${a.id} #2 middle 640x2", b.events.next())
        assertEquals("audio ${a.id} #3 end 0", b.events.next())
    }

    @Test
    fun `rename reaches peers`() {
        val (a, b) = pair()
        a.session.setName("Alicia")
        eventually { b.names() == setOf("Alicia") }
    }

    @Test
    fun `ping is measured`() {
        val (a, b) = pair()
        eventually { b.peers.get().single().pingMs != null && a.peers.get().single().pingMs != null }
    }

    @Test
    fun `bye removes a peer at once and its late packets are ignored`() {
        val (a, b) = pair()
        val aId = a.id
        a.session.setLocalSignal(true)
        assertEquals("on $aId", b.events.next())
        a.close()
        eventually(within = timing.timeoutMs / 2) { b.peers.get().isEmpty() }
        assertEquals("off $aId", b.events.next())

        // A late Hello from the departed session doesn't bring it back.
        rawSender().use { it.send(Message.Hello(aId, "Alice"), listOf(b.address)) }
        Thread.sleep(200)
        assertTrue(b.peers.get().isEmpty())
    }

    @Test
    fun `a silent peer times out`() {
        val b = node("Bob")
        rawSender().use { it.send(Message.Hello(1234, "Ghost"), listOf(b.address)) }
        eventually { b.names() == setOf("Ghost") }
        eventually(within = timing.timeoutMs * 2) { b.peers.get().isEmpty() }
    }

    @Test
    fun `gossip never adds a peer we can't hear ourselves`() {
        val a = node("Alice")
        val b = node("Bob")
        b.session.join(a.address)
        eventually { b.names() == setOf("Alice") }

        // A ghost that only talks to Alice: Bob hears of it through gossip, but it never answers Bob.
        rawSender().use { ghost ->
            repeat(10) {
                ghost.send(Message.Hello(1234, "Ghost"), listOf(a.address))
                Thread.sleep(50)
            }
            assertTrue("Ghost" in a.names())
            Thread.sleep(timing.gossipMs)
            assertEquals(setOf("Alice"), b.names())
        }
        // Once it's quiet, Alice drops it, and Bob still never listed it.
        eventually(within = timing.timeoutMs * 2) { a.names() == setOf("Bob") }
        assertEquals(setOf("Alice"), b.names())
    }

    @Test
    fun `other channels are ignored`() {
        val a = node("Alice", channel = 1)
        val b = node("Bob", channel = 2)
        b.session.join(a.address)
        Thread.sleep(timing.helloMs * 4)
        assertTrue(a.peers.get().isEmpty() && b.peers.get().isEmpty())
    }

    // ---- Helpers ----

    private fun pair(): Pair<Node, Node> {
        val a = node("Alice")
        val b = node("Bob")
        b.session.join(a.address)
        eventually { a.names() == setOf("Bob") && b.names() == setOf("Alice") }
        return a to b
    }

    private fun node(name: String, channel: Int = 1): Node = Node(name, channel).also { opened.add(it) }

    private fun rawSender() = UdpTransport(1, freePort())

    private inner class Node(val name: String, channel: Int) : AutoCloseable {
        private val port = freePort()
        val address = InetSocketAddress(InetAddress.getLoopbackAddress(), port)
        val peers = AtomicReference<List<PeerInfo>>(emptyList())
        val events = LinkedBlockingQueue<String>()
        val session = Session(UdpTransport(channel, port), Recorder(peers, events), name, timing = timing).also { it.start() }
        val id get() = session.sessionId
        private var closed = false

        fun names() = peers.get().map { it.name }.toSet()

        override fun close() {
            if (!closed) session.close()
            closed = true
        }
    }

    private class Recorder(
        private val peers: AtomicReference<List<PeerInfo>>,
        private val events: LinkedBlockingQueue<String>,
    ) : Session.Listener {
        override fun onPeersChanged(peers: List<PeerInfo>) = this.peers.set(peers)

        override fun onPeerSignalChanged(peerId: Int, on: Boolean) {
            events.add("${if (on) "on" else "off"} $peerId")
        }

        override fun onPeerAudio(peerId: Int, sequence: Int, flags: AudioFlags, pcm: ByteArray) {
            val kind = when {
                flags.endOfTransmission -> "end"
                flags.startOfTransmission -> "start"
                else -> "middle"
            }
            val fill = if (pcm.isEmpty()) "" else "x" + (pcm.distinct().singleOrNull() ?: "mixed")
            events.add("audio $peerId #$sequence $kind ${pcm.size}$fill")
        }
    }

    private fun LinkedBlockingQueue<String>.next() = poll(3, TimeUnit.SECONDS) ?: "nothing within 3 s"

    private fun eventually(within: Long = 3000, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(within)
        while (System.nanoTime() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        if (!condition()) fail("Condition not met within $within ms")
    }

    private fun freePort() = ServerSocket(0).use { it.localPort }
}
