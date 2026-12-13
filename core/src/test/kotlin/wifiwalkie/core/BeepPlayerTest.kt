package wifiwalkie.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BeepPlayerTest {
    private class NoSpeaker : AudioOutput {
        override fun start() {}
        override fun write(frame: ByteArray) {}
        override fun stop() {}
        override fun close() {}
    }

    private val beep = BeepPlayer(NoSpeaker(), sampleRate = 16_000, sliceMs = 5)

    private fun ByteArray.peak(): Int {
        val buffer = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
        return List(size / 2) { kotlin.math.abs(buffer.getShort().toInt()) }.max()
    }

    @Test
    fun `slices are five milliseconds long`() {
        assertEquals(16_000 * 5 / 1000 * 2, beep.slice().size)
    }

    @Test
    fun `silent until the volume is raised`() {
        assertEquals(0, beep.slice().peak())
        beep.volume = 1.0
        val rising = beep.slice().peak()
        assertTrue(rising in 1..BeepPlayer.PEAK.toInt(), "fades in across the first slice")
        // A 700 Hz wave peaks within each 5 ms slice (3.5 cycles).
        assertTrue(beep.slice().peak() in 5500..6000)
    }

    @Test
    fun `follows the volume and fades out without clicks`() {
        beep.volume = 1.0
        beep.slice()
        beep.volume = 0.25
        beep.slice()   // slides down across this slice
        assertTrue(beep.slice().peak() in 1300..1500, "a quarter of the volume")
        beep.volume = 0.0
        assertTrue(beep.slice().peak() <= 1500, "fades out across this slice")
        assertEquals(0, beep.slice().peak())
    }
}
