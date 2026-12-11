package wifiwalkie.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class ChannelCipherTest {
    private val message = Message.Hello(42, "Travis").encode()

    @Test
    fun `same channel opens what it sealed`() {
        val sealed = ChannelCipher(7).seal(message, 42, 1)
        assertEquals(message.size + ChannelCipher.OVERHEAD, sealed.size)
        assertContentEquals(message, ChannelCipher(7).open(sealed))
    }

    @Test
    fun `other channels can't open it`() {
        val sealed = ChannelCipher(7).seal(message, 42, 1)
        for (channel in Channels.FIRST..Channels.LAST) {
            if (channel != 7) assertNull(ChannelCipher(channel).open(sealed), "channel $channel")
        }
    }

    @Test
    fun `any changed byte is rejected`() {
        val cipher = ChannelCipher(3)
        val sealed = cipher.seal(message, 42, 9)
        for (i in sealed.indices) {
            val damaged = sealed.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertNull(cipher.open(damaged), "byte $i changed")
        }
        assertNull(cipher.open(sealed.copyOf(sealed.size - 1)), "cut short")
        assertNull(cipher.open(ByteArray(0)))
    }

    @Test
    fun `header is W and the protocol version in the clear`() {
        val sealed = ChannelCipher(1).seal(message, 42, 1)
        assertEquals('W'.code.toByte(), sealed[0])
        assertEquals(Message.PROTOCOL_VERSION.toByte(), sealed[1])
        // Version 1 copies expect a message type here, so they reject these packets.
        assertNull(Message.decode(sealed))
    }

    @Test
    fun `each counter gives a different nonce and ciphertext`() {
        val cipher = ChannelCipher(1)
        val first = cipher.seal(message, 42, 1)
        val second = cipher.seal(message, 42, 2)
        assertNotEquals(first.toList(), second.toList())
        assertContentEquals(message, cipher.open(second))
    }

    @Test
    fun `largest message fits in the largest packet`() {
        val largest = Message.AudioFrame(1, 1, AudioFlags.MIDDLE_FRAME, ByteArray(Message.MAX_PCM_BYTES)).encode()
        val sealed = ChannelCipher(1).seal(largest, 1, 1)
        assertEquals(ChannelCipher.MAX_PACKET_SIZE, sealed.size)
        assertEquals(1400, sealed.size)
        assertContentEquals(largest, ChannelCipher(1).open(sealed))
    }
}
