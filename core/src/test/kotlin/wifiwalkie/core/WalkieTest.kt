package wifiwalkie.core

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

class WalkieTest {

    /**
     * A pretend local network in memory. Each device has an address on port 31771;
     * announcements reach every device on the same channel (like multicast with
     * the channel encryption), unless [multicast] is off.
     */
    private class FakeNetwork(val multicast: Boolean = true) {
        private class Node(val channel: Int, val deliver: (Message, InetSocketAddress) -> Unit)

        private val nodes = ConcurrentHashMap<InetSocketAddress, Node>()
        private val delivery = Executors.newSingleThreadExecutor { Thread(it, "fake-network").apply { isDaemon = true } }

        fun transport(channel: Int, address: InetSocketAddress): Transport = object : Transport {
            override fun start(onMessage: (Message, InetSocketAddress) -> Unit) {
                nodes[address] = Node(channel, onMessage)
            }

            override fun send(message: Message, to: Collection<InetSocketAddress>) {
                for (target in to) deliver(message, target)
            }

            override fun announce(message: Message) {
                if (multicast) for (target in nodes.keys) if (target != address) deliver(message, target)
            }

            override fun close() {
                nodes.remove(address)
            }

            private fun deliver(message: Message, target: InetSocketAddress) = delivery.execute {
                val node = nodes[target]
                if (node != null && node.channel == channel) node.deliver(message, address)
            }
        }
    }

    private class MemorySettings(override var name: String, override var channel: Int = 1) : WalkieSettings {
        override var halfDuplex = false
    }

    private class SilentSpeaker : AudioOutput {
        override fun start() {}
        override fun write(frame: ByteArray) = Thread.sleep(20)
        override fun stop() {}
        override fun close() {}
    }

    private val timing = SessionTiming(helloMs = 100, timeoutMs = 600, gossipMs = 300, pingMs = 150, byeIgnoreMs = 600)
    private val opened = ArrayList<Walkie>()

    @AfterTest
    fun closeAll() = opened.forEach { it.close() }

    private fun walkie(network: FakeNetwork, name: String, ip: String, channel: Int = 1, connect: Boolean = true): Walkie {
        val address = InetAddress.getByName(ip) as Inet4Address
        return Walkie(
            settings = MemorySettings(name, channel),
            openSpeaker = { SilentSpeaker() },
            openBeep = { null },
            openMicrophone = { error("no microphone in tests") },
            localIpv4 = { address },
            networkName = { "Test Wi-Fi" },
            openTransport = { ch -> network.transport(ch, InetSocketAddress(address, Channels.PORT)) },
            timing = timing,
            suggestJoinCodeAfterMs = 300,
        ).also {
            opened.add(it)
            it.start()
            if (connect) it.connect()
        }
    }

    private fun Walkie.names() = state.peers.map { it.name }.toSet()

    @Test
    fun `starts disconnected until asked to connect`() {
        val net = FakeNetwork()
        val a = walkie(net, "Alice", "10.0.0.1", connect = false)
        val b = walkie(net, "Bob", "10.0.0.2")
        Thread.sleep(300)
        assertFalse(a.state.connected)
        assertTrue(b.state.peers.isEmpty())
        a.connect()
        eventually { a.names() == setOf("Bob") && b.names() == setOf("Alice") }
    }

    @Test
    fun `devices on the same channel find each other`() {
        val net = FakeNetwork()
        val a = walkie(net, "Alice", "10.0.0.1")
        val b = walkie(net, "Bob", "10.0.0.2")
        eventually { a.names() == setOf("Bob") && b.names() == setOf("Alice") }
        assertTrue(a.state.connected)
        assertEquals("Test Wi-Fi", a.state.networkName)
    }

    @Test
    fun `other channels stay apart until you tune in`() {
        val net = FakeNetwork()
        val a = walkie(net, "Alice", "10.0.0.1", channel = 7)
        val b = walkie(net, "Bob", "10.0.0.2", channel = 8)
        Thread.sleep(400)
        assertTrue(a.state.peers.isEmpty() && b.state.peers.isEmpty())
        b.setChannel(7)
        eventually { a.names() == setOf("Bob") && b.names() == setOf("Alice") }
        assertEquals(7, b.state.channel)
    }

    @Test
    fun `disconnect shows nobody and others drop you at once`() {
        val net = FakeNetwork()
        val a = walkie(net, "Alice", "10.0.0.1")
        val b = walkie(net, "Bob", "10.0.0.2")
        eventually { a.names() == setOf("Bob") }
        b.disconnect()
        eventually(within = 400) { a.state.peers.isEmpty() }
        assertFalse(b.state.connected)
        assertTrue(b.state.peers.isEmpty())
        // The channel can still be changed while disconnected, without connecting.
        b.setChannel(9)
        eventually { b.state.channel == 9 }
        assertFalse(b.state.connected)
        b.setChannel(1)
        b.connect()
        eventually { a.names() == setOf("Bob") }
    }

    @Test
    fun `a join code works without multicast and picks the channel`() {
        val net = FakeNetwork(multicast = false)
        val a = walkie(net, "Alice", "10.0.0.1", channel = 23)
        val b = walkie(net, "Bob", "10.0.0.2", channel = 1)
        eventually { a.state.joinCode != null }
        Thread.sleep(300)
        assertTrue(b.state.peers.isEmpty())

        val result = b.join(a.state.joinCode!!)
        assertIs<JoinCode.Result.Valid>(result)
        eventually { a.names() == setOf("Bob") && b.names() == setOf("Alice") }
        assertEquals(23, b.state.channel)
        assertIs<JoinCode.Result.Typo>(b.join("AAA-AAA-AAB"))
    }

    @Test
    fun `morse from a peer lights them up, decodes, and can be muted`() {
        val net = FakeNetwork()
        val a = walkie(net, "Alice", "10.0.0.1")
        val b = walkie(net, "Bob", "10.0.0.2")
        eventually { b.names() == setOf("Alice") }

        a.setMorseMode(true)
        a.setPressed(true)
        eventually { b.state.peers.single().keying }
        assertTrue(a.state.pressing)
        Thread.sleep(100)
        a.setPressed(false)
        eventually { !b.state.peers.single().keying }
        eventually(within = 2000) { b.state.peers.single().morse == "E" }
        assertEquals(listOf("E"), b.morseHistory(b.state.peers.single().id))
        assertTrue(b.state.peers.single().hasMorseHistory)
        assertFalse(a.state.peers.single().hasMorseHistory)

        val aliceId = b.state.peers.single().id
        b.toggleMute(aliceId)
        eventually { b.state.peers.single().muted }
    }

    @Test
    fun `an empty channel suggests a join code after a while`() {
        val net = FakeNetwork()
        val a = walkie(net, "Alice", "10.0.0.1")
        assertFalse(a.state.suggestJoinCode)
        eventually { a.state.suggestJoinCode }
        walkie(net, "Bob", "10.0.0.2")
        eventually { !a.state.suggestJoinCode }
    }

    @Test
    fun `rename reaches peers and is remembered`() {
        val net = FakeNetwork()
        val a = walkie(net, "Alice", "10.0.0.1")
        val b = walkie(net, "Bob", "10.0.0.2")
        eventually { b.names() == setOf("Alice") }
        a.rename("  Alicia ")
        eventually { b.names() == setOf("Alicia") }
        assertEquals("Alicia", a.state.name)
    }

    private fun eventually(within: Long = 3000, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(within)
        while (System.nanoTime() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        if (!condition()) fail("Condition not met within $within ms")
    }
}
