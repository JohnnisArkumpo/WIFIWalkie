package wifiwalkie.core

import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer

/**
 * Everything sent between copies of the program.
 *
 * Wire format: magic `W`, a type byte, then the fields in declared order. Ints
 * are 4 bytes and longs 8 bytes, big-endian. Details are on each type. On the
 * network each message travels inside a [ChannelCipher] envelope.
 */
sealed class Message {
    /** The sender's random ID for this run of the program. */
    abstract val sessionId: Int

    /**
     * "I'm here, and this is my name." Sent every second, which keeps the sender
     * alive in everyone's list. [name] is one length byte followed by its UTF-8 bytes.
     */
    data class Hello(override val sessionId: Int, val name: String) : Message() {
        init {
            require(name.toByteArray(Charsets.UTF_8).size <= MAX_NAME_BYTES) { "Name is over $MAX_NAME_BYTES bytes" }
        }
    }

    /**
     * The sender's Morse on/off state. Each one carries the full state rather than a
     * "pressed" or "released" event, so if one is lost (possible over UDP) the next
     * one corrects it. `on` is one byte, 0 or 1.
     */
    data class Signal(override val sessionId: Int, val sequence: Int, val on: Boolean) : Message()

    /**
     * One frame of audio in [AudioSpec] format, after a flags byte (see [AudioFlags]).
     * The audio fills the rest of the message. The end-of-transmission frame has no audio.
     */
    class AudioFrame(
        override val sessionId: Int,
        val sequence: Int,
        val flags: AudioFlags,
        val pcm: ByteArray,
    ) : Message() {
        init {
            require(pcm.size <= MAX_PCM_BYTES) { "Audio frame is over $MAX_PCM_BYTES bytes" }
        }
    }

    /** The sender is leaving the channel. */
    data class Bye(override val sessionId: Int) : Message()

    /**
     * The peers the sender hears directly, so the receiver can find them too.
     * A count byte, then per peer: session ID, address length (4 or 16), address, port (2 bytes).
     */
    data class Peers(override val sessionId: Int, val peers: List<PeerAddress>) : Message() {
        init {
            require(peers.size <= MAX_PEERS_LISTED) { "Over $MAX_PEERS_LISTED peers" }
        }
    }

    /** Asks the receiver to echo [timestamp] back in a [Pong]. [timestamp] is on the sender's own clock. */
    data class Ping(override val sessionId: Int, val timestamp: Long) : Message()

    /** The answer to a [Ping], carrying its [timestamp] unchanged. */
    data class Pong(override val sessionId: Int, val timestamp: Long) : Message()

    fun encode(): ByteArray = when (this) {
        is Hello -> {
            val nameBytes = name.toByteArray(Charsets.UTF_8)
            header(HELLO, 4 + 1 + nameBytes.size)
                .putInt(sessionId)
                .put(nameBytes.size.toByte())
                .put(nameBytes)
        }
        is Signal -> header(SIGNAL, 4 + 4 + 1)
            .putInt(sessionId)
            .putInt(sequence)
            .put((if (on) 1 else 0).toByte())
        is AudioFrame -> header(AUDIO, AUDIO_HEADER_SIZE - HEADER_SIZE + pcm.size)
            .putInt(sessionId)
            .putInt(sequence)
            .put(flags.toByte())
            .put(pcm)
        is Bye -> header(BYE, 4)
            .putInt(sessionId)
        is Peers -> {
            val buffer = header(PEERS, 4 + 1 + peers.sumOf { 4 + 1 + it.address.address.address.size + 2 })
                .putInt(sessionId)
                .put(peers.size.toByte())
            for (peer in peers) {
                val address = peer.address.address.address
                buffer.putInt(peer.sessionId).put(address.size.toByte()).put(address).putShort(peer.address.port.toShort())
            }
            buffer
        }
        is Ping -> header(PING, 4 + 8).putInt(sessionId).putLong(timestamp)
        is Pong -> header(PONG, 4 + 8).putInt(sessionId).putLong(timestamp)
    }.array()

    companion object {
        /** Sent in the clear in every envelope; see [ChannelCipher]. Version 1 was the 1:1 app. */
        const val PROTOCOL_VERSION = 2

        /** Largest encoded message in bytes. With the envelope's 30 bytes it fits in one 1400-byte UDP packet. */
        const val MAX_SIZE = 1370
        const val MAX_NAME_BYTES = 64

        /** Most peers in one [Peers] message; at most 27 bytes each, so it always fits in [MAX_SIZE]. */
        const val MAX_PEERS_LISTED = 50

        private const val MAGIC = 'W'.code.toByte()
        private const val HELLO = 'H'.code.toByte()
        private const val SIGNAL = 'S'.code.toByte()
        private const val AUDIO = 'A'.code.toByte()
        private const val BYE = 'B'.code.toByte()
        private const val PEERS = 'P'.code.toByte()
        private const val PING = 'I'.code.toByte()
        private const val PONG = 'O'.code.toByte()

        private const val HEADER_SIZE = 2
        private const val AUDIO_HEADER_SIZE = HEADER_SIZE + 4 + 4 + 1
        const val MAX_PCM_BYTES = MAX_SIZE - AUDIO_HEADER_SIZE

        private fun header(type: Byte, bodySize: Int): ByteBuffer =
            ByteBuffer.allocate(HEADER_SIZE + bodySize).put(MAGIC).put(type)

        /**
         * Reads the first [length] bytes of [bytes], or returns null if they aren't
         * exactly one valid message. Never throws.
         */
        fun decode(bytes: ByteArray, length: Int = bytes.size): Message? {
            if (length !in HEADER_SIZE..minOf(bytes.size, MAX_SIZE) || bytes[0] != MAGIC) return null
            val buffer = ByteBuffer.wrap(bytes, HEADER_SIZE, length - HEADER_SIZE)
            return try {
                val message = when (bytes[1]) {
                    HELLO -> Hello(buffer.getInt(), readName(buffer) ?: return null)
                    SIGNAL -> Signal(buffer.getInt(), buffer.getInt(), readBoolean(buffer) ?: return null)
                    AUDIO -> AudioFrame(
                        sessionId = buffer.getInt(),
                        sequence = buffer.getInt(),
                        flags = AudioFlags.fromByte(buffer.get()),
                        pcm = ByteArray(buffer.remaining()).also { buffer.get(it) },
                    )
                    BYE -> Bye(buffer.getInt())
                    PEERS -> Peers(buffer.getInt(), readPeers(buffer) ?: return null)
                    PING -> Ping(buffer.getInt(), buffer.getLong())
                    PONG -> Pong(buffer.getInt(), buffer.getLong())
                    else -> return null
                }
                if (buffer.hasRemaining()) null else message
            } catch (e: BufferUnderflowException) {
                null
            } catch (e: IllegalArgumentException) {
                // A name whose bytes aren't valid UTF-8 can grow past the limit once decoded.
                null
            }
        }

        private fun readBoolean(buffer: ByteBuffer): Boolean? = when (buffer.get().toInt()) {
            0 -> false
            1 -> true
            else -> null
        }

        private fun readName(buffer: ByteBuffer): String? {
            val size = buffer.get().toInt() and 0xFF
            if (size > MAX_NAME_BYTES) return null
            val bytes = ByteArray(size).also { buffer.get(it) }
            return String(bytes, Charsets.UTF_8)
        }

        private fun readPeers(buffer: ByteBuffer): List<PeerAddress>? {
            val count = buffer.get().toInt() and 0xFF
            if (count > MAX_PEERS_LISTED) return null
            return List(count) {
                val sessionId = buffer.getInt()
                val addressSize = buffer.get().toInt()
                if (addressSize != 4 && addressSize != 16) return null
                val address = InetAddress.getByAddress(ByteArray(addressSize).also { buffer.get(it) })
                val port = buffer.getShort().toInt() and 0xFFFF
                PeerAddress(sessionId, InetSocketAddress(address, port))
            }
        }
    }
}

/** A peer's session ID and where to reach it, as listed in [Message.Peers]. */
data class PeerAddress(val sessionId: Int, val address: InetSocketAddress)
