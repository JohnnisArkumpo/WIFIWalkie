package wifiwalkie.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AudioMixerTest {

    /** A speaker the tests never start; they call mix() with exact times instead. */
    private class SilentOutput : AudioOutput {
        override fun start() {}
        override fun write(frame: ByteArray) {}
        override fun stop() {}
        override fun close() {}
    }

    private val talkingEvents = mutableListOf<String>()
    private var clock = 0L
    private val mixer = AudioMixer(SilentOutput(), PlayoutConfig(initialDelayMs = 40, maxDelayMs = 400, talkingHangoverMs = 60)) { id, on ->
        talkingEvents += "$clock $id ${if (on) "on" else "off"}"
    }

    /** A frame whose every sample is [value]. */
    private fun frame(value: Int): ByteArray {
        val buffer = ByteBuffer.allocate(AudioSpec.FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        repeat(AudioSpec.SAMPLES_PER_FRAME) { buffer.putShort(value.toShort()) }
        return buffer.array()
    }

    private fun ByteArray.samples(): Set<Int> {
        val buffer = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
        return List(size / 2) { buffer.getShort().toInt() }.toSet()
    }

    /** [peers] each send [count] frames of their own value, one every 20 ms from [startMs]; returns what plays each 20 ms. */
    private fun run(vararg peers: Triple<Int, Int, Long>, count: Int = 10, untilMs: Long = 600, endMarkers: Boolean = false): List<Set<Int>?> {
        val played = ArrayList<Set<Int>?>()
        for (t in 0..untilMs step 20) {
            clock = t
            for ((id, value, startMs) in peers) {
                val index = ((t - startMs) / 20).toInt()
                if (t < startMs) continue
                if (index < count) {
                    val flags = if (index == 0) AudioFlags.START_FRAME else AudioFlags.MIDDLE_FRAME
                    mixer.push(id, index + 1, flags, frame(value), t)
                } else if (index == count && endMarkers) {
                    mixer.push(id, count + 1, AudioFlags.END_FRAME, ByteArray(0), t)
                }
            }
            played += mixer.mix(t)?.samples()
        }
        return played
    }

    @Test
    fun `one peer plays unchanged`() {
        val played = run(Triple(1, 1000, 0L))
        assertEquals(10, played.count { it == setOf(1000) })
        assertTrue(played.all { it == null || it == setOf(1000) })
    }

    @Test
    fun `two peers are added together`() {
        val played = run(Triple(1, 1000, 0L), Triple(2, -300, 0L))
        assertEquals(10, played.count { it == setOf(700) })
    }

    @Test
    fun `loud voices are clamped instead of wrapping around`() {
        val played = run(Triple(1, 30000, 0L), Triple(2, 30000, 0L), Triple(3, -10, 0L))
        assertEquals(10, played.count { it == setOf(Short.MAX_VALUE.toInt()) })
        val quietPlayed = run(Triple(4, -30000, 1000L), Triple(5, -30000, 1000L), untilMs = 1600)
        assertTrue(quietPlayed.any { it == setOf(Short.MIN_VALUE.toInt()) })
    }

    @Test
    fun `each peer has its own talking light`() {
        run(Triple(1, 1000, 0L), Triple(2, 500, 100L), endMarkers = true)
        assertEquals(listOf("40 1 on", "140 2 on", "240 1 off", "340 2 off"), talkingEvents)
    }

    @Test
    fun `anyone talking follows playback`() {
        assertFalse(mixer.anyoneTalking)
        run(Triple(1, 1000, 0L), untilMs = 100)
        assertTrue(mixer.anyoneTalking)
    }

    @Test
    fun `while muted nothing is heard but talking lights and timing carry on`() {
        mixer.muted = true
        val played = run(Triple(1, 1000, 0L), Triple(2, 500, 0L), count = 10, untilMs = 140)
        assertTrue(played.all { it == null })
        assertTrue(mixer.anyoneTalking)
        // Unmuting mid-transmission picks up right where playback is, both voices mixed.
        mixer.muted = false
        assertEquals(setOf(1500), mixer.mix(160)?.samples())
    }

    @Test
    fun `peers that leave are dropped`() {
        run(Triple(1, 1000, 0L), untilMs = 100)
        mixer.retainPeers(emptySet())
        assertFalse(mixer.anyoneTalking)
        assertNull(mixer.mix(120))
    }
}
