package wifiwalkie.core

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The envelope every packet travels in, encrypted with a key that comes from the
 * channel number. Copies on other channels can't decrypt it, so they ignore it.
 *
 * This keeps channels apart, like a real walkie; it isn't real security, since
 * anyone with the app can try all the channels.
 *
 * Envelope: `W`, the protocol version (1 byte), a 12-byte nonce (the sender's
 * session ID + an 8-byte counter), the AES-128-GCM ciphertext, and the 16-byte tag.
 * The first two bytes are sent in the clear but covered by the tag.
 */
class ChannelCipher(val channel: Int) {
    private val key: SecretKeySpec

    init {
        require(Channels.isValid(channel)) { "No channel $channel" }
        val hash = MessageDigest.getInstance("SHA-256").digest("WIFIWalkie channel $channel".toByteArray(Charsets.UTF_8))
        key = SecretKeySpec(hash.copyOf(KEY_BYTES), "AES")
    }

    /**
     * Encrypts [message]. [counter] must never repeat for the same [sessionId] on
     * this channel; a nonce used twice would weaken the encryption.
     */
    fun seal(message: ByteArray, sessionId: Int, counter: Long): ByteArray {
        val nonce = ByteBuffer.allocate(NONCE_BYTES).putInt(sessionId).putLong(counter).array()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(HEADER)
        return HEADER + nonce + cipher.doFinal(message)
    }

    /** The message inside the first [length] bytes of [packet], or null if it's from another channel, damaged, or not ours. */
    fun open(packet: ByteArray, length: Int = packet.size): ByteArray? {
        if (length !in OVERHEAD..minOf(packet.size, MAX_PACKET_SIZE)) return null
        if (packet[0] != HEADER[0] || packet[1] != HEADER[1]) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, packet, HEADER.size, NONCE_BYTES))
            cipher.updateAAD(HEADER)
            cipher.doFinal(packet, HEADER.size + NONCE_BYTES, length - HEADER.size - NONCE_BYTES)
        } catch (e: GeneralSecurityException) {
            null
        }
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_BYTES = 16
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private val HEADER = byteArrayOf('W'.code.toByte(), Message.PROTOCOL_VERSION.toByte())

        /** Bytes the envelope adds to a message: header, nonce and tag. */
        const val OVERHEAD = 2 + NONCE_BYTES + TAG_BITS / 8

        /** Largest packet: the largest message in its envelope. */
        const val MAX_PACKET_SIZE = Message.MAX_SIZE + OVERHEAD
    }
}
