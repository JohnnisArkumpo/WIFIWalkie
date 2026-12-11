package wifiwalkie.core

import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class MessageTest {

    @Test
    fun `hello round-trips`() {
        for (name in listOf("Travis 🌮", "")) {
            val hello = Message.Hello(-12345, name)
            assertEquals(hello, Message.decode(hello.encode()))
        }
    }

    @Test
    fun `signal round-trips both ways`() {
        for (on in listOf(true, false)) {
            val signal = Message.Signal(42, Int.MAX_VALUE, on)
            assertEquals(signal, Message.decode(signal.encode()))
        }
    }

    @Test
    fun `audio frame round-trips with every flag`() {
        val pcm = ByteArray(640) { it.toByte() }
        for (flags in listOf(AudioFlags.START_FRAME, AudioFlags.MIDDLE_FRAME, AudioFlags(true, true))) {
            val decoded = assertIs<Message.AudioFrame>(Message.decode(Message.AudioFrame(9, 1000, flags, pcm).encode()))
            assertEquals(9, decoded.sessionId)
            assertEquals(1000, decoded.sequence)
            assertEquals(flags, decoded.flags)
            assertContentEquals(pcm, decoded.pcm)
        }
        val end = assertIs<Message.AudioFrame>(Message.decode(Message.AudioFrame(9, 1001, AudioFlags.END_FRAME, ByteArray(0)).encode()))
        assertEquals(AudioFlags.END_FRAME, end.flags)
        assertEquals(0, end.pcm.size)
    }

    @Test
    fun `largest audio frame fits in MAX_SIZE`() {
        val pcm = ByteArray(Message.MAX_PCM_BYTES)
        val bytes = Message.AudioFrame(1, 1, AudioFlags.MIDDLE_FRAME, pcm).encode()
        assertEquals(Message.MAX_SIZE, bytes.size)
        assertIs<Message.AudioFrame>(Message.decode(bytes))
        assertFailsWith<IllegalArgumentException> { Message.AudioFrame(1, 1, AudioFlags.MIDDLE_FRAME, ByteArray(pcm.size + 1)) }
    }

    @Test
    fun `bye ping and pong round-trip`() {
        for (message in listOf(Message.Bye(Int.MIN_VALUE), Message.Ping(3, Long.MIN_VALUE), Message.Pong(-3, 123_456_789_012L))) {
            assertEquals(message, Message.decode(message.encode()))
        }
    }

    @Test
    fun `peers round-trip with IPv4 and IPv6`() {
        val peers = Message.Peers(
            7,
            listOf(
                PeerAddress(1, InetSocketAddress(InetAddress.getByName("10.48.78.64"), Channels.PORT)),
                PeerAddress(-2, InetSocketAddress(InetAddress.getByName("fe80::1"), 65535)),
            ),
        )
        assertEquals(peers, Message.decode(peers.encode()))
        assertEquals(Message.Peers(7, emptyList()), Message.decode(Message.Peers(7, emptyList()).encode()))
    }

    @Test
    fun `a full peers list fits in MAX_SIZE`() {
        val address = InetSocketAddress(InetAddress.getByName("::2"), 1)
        val peers = Message.Peers(1, List(Message.MAX_PEERS_LISTED) { PeerAddress(it, address) })
        val bytes = peers.encode()
        assert(bytes.size <= Message.MAX_SIZE) { "${bytes.size} bytes" }
        assertEquals(peers, Message.decode(bytes))
        assertFailsWith<IllegalArgumentException> { Message.Peers(1, List(Message.MAX_PEERS_LISTED + 1) { PeerAddress(it, address) }) }
    }

    @Test
    fun `wire format matches the shared contract`() {
        assertContentEquals(
            byteArrayOf('W'.code.toByte(), 'S'.code.toByte(), 0, 0, 1, 2, 0, 0, 0, 3, 1),
            Message.Signal(0x0102, 3, true).encode(),
        )
        // Start is bit 0 and end is bit 1. Reserved flag bits are written as 0 and ignored when read.
        val audio = Message.AudioFrame(0, 0, AudioFlags(true, true), byteArrayOf(5)).encode()
        assertEquals(3, audio[10].toInt())
        audio[10] = 0b1111_1100.toByte()
        assertEquals(AudioFlags.MIDDLE_FRAME, assertIs<Message.AudioFrame>(Message.decode(audio)).flags)
    }

    @Test
    fun `decode uses only the first length bytes`() {
        val bytes = Message.Bye(5).encode() + ByteArray(20)
        assertEquals(Message.Bye(5), Message.decode(bytes, 6))
    }

    @Test
    fun `junk returns null`() {
        val signal = Message.Signal(1, 2, true).encode()
        val hello = Message.Hello(2, "abc").encode()
        val peers = Message.Peers(1, listOf(PeerAddress(2, InetSocketAddress(InetAddress.getByName("10.0.0.1"), 3)))).encode()
        val junk = listOf(
            byteArrayOf(),
            byteArrayOf('W'.code.toByte()),
            signal.copyOf(signal.size - 1),                             // too short
            signal + 0,                                                 // leftover byte
            signal.copyOf().also { it[0] = 'X'.code.toByte() },          // wrong magic
            signal.copyOf().also { it[1] = 'Z'.code.toByte() },          // unknown type
            signal.copyOf().also { it[10] = 2 },                         // on isn't 0 or 1
            hello.copyOf().also { it[6] = 4 },                           // name length past the end
            hello.copyOf().also { it[6] = (Message.MAX_NAME_BYTES + 1).toByte() },
            peers.copyOf().also { it[6] = 2 },                           // more peers than present
            peers.copyOf().also { it[11] = 5 },                          // address length isn't 4 or 16
            ByteArray(Message.MAX_SIZE + 1).also { it[0] = 'W'.code.toByte(); it[1] = 'A'.code.toByte() },
            ByteArray(500) { it.toByte() },
        )
        for (bytes in junk) assertNull(Message.decode(bytes), "decoded ${bytes.size} junk bytes")
        assertNull(Message.decode(signal, signal.size + 1), "length past the end of the array")
    }

    @Test
    fun `name bytes that are not UTF-8 never throw`() {
        val name = ByteArray(Message.MAX_NAME_BYTES) { 0xFF.toByte() }
        val bytes = byteArrayOf('W'.code.toByte(), 'H'.code.toByte(), 0, 0, 0, 1, name.size.toByte()) + name
        Message.decode(bytes)   // null or a Hello; either is fine, as long as it doesn't throw
    }
}
