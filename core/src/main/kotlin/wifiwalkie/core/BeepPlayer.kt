package wifiwalkie.core

import java.io.Closeable
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/**
 * The Morse beep, on its own speaker output so it starts and stops as quickly
 * as the lights. (Voices go through [AudioMixer], whose output keeps a cushion
 * of queued audio so speech never stutters; the beep would wait behind it.)
 *
 * It writes a short slice of tone every [sliceMs], always, silent when [volume]
 * is 0, so the output never runs dry and the delay stays as short as its buffer.
 * Each slice slides from the last volume to the new one, so changes never click.
 *
 * [output] should have a small buffer, and play 16-bit mono PCM at [sampleRate].
 */
class BeepPlayer(
    private val output: AudioOutput,
    private val sampleRate: Int = AudioSpec.SAMPLE_RATE,
    sliceMs: Int = 5,
) : Closeable {

    /** How loud the beep is, from 0 (silent) to 1. Set it whenever anyone's key goes up or down. */
    @Volatile var volume = 0.0

    private val samplesPerSlice = sampleRate * sliceMs / 1000
    private val step = 2 * PI * TONE_HZ / sampleRate

    // Only touched by slice().
    private var lastVolume = 0.0
    private var phase = 0.0

    @Volatile private var running = false
    private var player: Thread? = null

    /** The next slice of 16-bit little-endian PCM. Called by the playing thread; public for tests. */
    fun slice(): ByteArray {
        val target = volume.coerceIn(0.0, 1.0)
        val start = lastVolume
        val out = ByteArray(samplesPerSlice * 2)
        if (start != 0.0 || target != 0.0) {
            for (i in 0 until samplesPerSlice) {
                val level = start + (target - start) * (i + 1) / samplesPerSlice
                val sample = (sin(phase) * PEAK * level).toInt()
                out[2 * i] = sample.toByte()
                out[2 * i + 1] = (sample shr 8).toByte()
                phase += step
            }
            phase %= 2 * PI
        }
        lastVolume = target
        return out
    }

    fun start() {
        output.start()
        running = true
        player = thread(name = "morse-beep", isDaemon = true) {
            while (running) output.write(slice())
        }
    }

    override fun close() {
        running = false
        player?.join(100)
        output.close()
    }

    companion object {
        /** The beep's pitch, close to a classic Morse sidetone. */
        const val TONE_HZ = 700.0
        const val PEAK = 6000.0
    }
}
