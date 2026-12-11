package wifiwalkie.core

/**
 * Marks where a push-to-talk press begins and ends. On the wire it's one byte:
 * bit 0 is [startOfTransmission], bit 1 is [endOfTransmission], and the other
 * bits are reserved, written as 0 and ignored when read.
 */
data class AudioFlags(
    /** The first frame of a press. */
    val startOfTransmission: Boolean = false,
    /** Sent once, with no audio, after the last frame of a press. */
    val endOfTransmission: Boolean = false,
) {
    fun toByte(): Byte = ((if (startOfTransmission) START else 0) or (if (endOfTransmission) END else 0)).toByte()

    companion object {
        private const val START = 1
        private const val END = 2

        val START_FRAME = AudioFlags(startOfTransmission = true)
        val MIDDLE_FRAME = AudioFlags()
        val END_FRAME = AudioFlags(endOfTransmission = true)

        fun fromByte(byte: Byte) = AudioFlags(
            startOfTransmission = byte.toInt() and START != 0,
            endOfTransmission = byte.toInt() and END != 0,
        )
    }
}
