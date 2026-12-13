package wifiwalkie.core

import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/**
 * Plays everyone's audio, and the Morse beep, through one speaker. Each peer gets its own
 * [PlayoutBuffer]; every 20 ms the mixer takes the next frame from each and adds
 * them together. [AudioOutput.write] blocking is what paces the loop.
 *
 * With [oneTalkerAtATime] on, only the first peer to start talking is heard until
 * their transmission ends; anyone talking over them is dropped. If two start in
 * the same 20 ms, the lower peer ID wins, so the choice doesn't flicker. This is a
 * local listening preference and changes nothing on the network.
 *
 * [onTalkingChanged] follows each peer's playback (whether or not one-talker mode
 * mutes them), and is called on the mixer's thread.
 */
class AudioMixer(
    private val output: AudioOutput,
    private val config: PlayoutConfig = PlayoutConfig(),
    private val onTalkingChanged: (peerId: Int, talking: Boolean) -> Unit = { _, _ -> },
) : Closeable {

    @Volatile var oneTalkerAtATime = false

    /** How loud the Morse beep is, from 0 (silent) to 1. Set it whenever anyone's key goes up or down. */
    @Volatile var toneVolume = 0.0

    // Only touched on the mixing thread.
    private var lastToneVolume = 0.0
    private var tonePhase = 0.0

    private val buffers = ConcurrentHashMap<Int, PlayoutBuffer>()
    private val talking: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** The peer being heard in one-talker mode. Only touched on the mixing thread. */
    private var floor: Int? = null

    @Volatile private var running = false
    private var player: Thread? = null

    /** True while any peer's voice is playing, for disabling Talk in one-talker mode. */
    val anyoneTalking: Boolean get() = talking.isNotEmpty()

    /** One frame (or the end marker) from [peerId]. Call from any thread. */
    fun push(peerId: Int, sequence: Int, flags: AudioFlags, pcm: ByteArray, arrivalMs: Long = nowMs()) {
        val buffer = buffers.computeIfAbsent(peerId) { id ->
            PlayoutBuffer(config) { on ->
                if (on) talking.add(id) else talking.remove(id)
                onTalkingChanged(id, on)
            }
        }
        if (flags.endOfTransmission) {
            buffer.endOfTransmission(sequence, arrivalMs)
        } else {
            buffer.push(sequence, flags.startOfTransmission, pcm, arrivalMs)
        }
    }

    /** Drops the buffers of peers that are no longer here. Pass the IDs of the peers still present. */
    fun retainPeers(peerIds: Set<Int>) {
        for (id in buffers.keys.toList()) {
            if (id !in peerIds) buffers.remove(id)?.reset()
        }
    }

    /**
     * The next 20 ms of mixed audio, or null for silence. Called once per frame by
     * the mixing thread; public so tests can drive it with exact times.
     */
    fun mix(nowMs: Long): ByteArray? {
        val frames = ArrayList<Pair<Int, ByteArray>>()
        // Every buffer is popped, heard or not, so each keeps its own timing.
        for ((id, buffer) in buffers) buffer.pop(nowMs)?.let { frames.add(id to it) }

        val heard = if (oneTalkerAtATime) {
            val current = floor
            if (current == null || current !in talking) floor = frames.minOfOrNull { it.first }
            frames.filter { it.first == floor }
        } else {
            floor = null
            frames
        }
        val targetTone = toneVolume.coerceIn(0.0, 1.0)
        if (heard.isEmpty() && targetTone == 0.0 && lastToneVolume == 0.0) return null

        val mixed = IntArray(AudioSpec.SAMPLES_PER_FRAME)
        for ((_, frame) in heard) {
            for (i in 0 until minOf(mixed.size, frame.size / 2)) {
                mixed[i] += (frame[2 * i].toInt() and 0xFF) or (frame[2 * i + 1].toInt() shl 8)
            }
        }
        addTone(mixed, targetTone)
        val out = ByteArray(AudioSpec.FRAME_BYTES)
        for (i in mixed.indices) {
            val sample = mixed[i].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[2 * i] = sample.toByte()
            out[2 * i + 1] = (sample shr 8).toByte()
        }
        return out
    }

    /**
     * Adds the Morse beep, sliding its volume from the last frame's to [target]
     * across this frame so it never clicks. The wave carries on from frame to frame.
     */
    private fun addTone(mixed: IntArray, target: Double) {
        val start = lastToneVolume
        if (start == 0.0 && target == 0.0) return
        for (i in mixed.indices) {
            val volume = start + (target - start) * (i + 1) / mixed.size
            mixed[i] += (sin(tonePhase) * TONE_PEAK * volume).toInt()
            tonePhase += TONE_STEP
        }
        tonePhase %= 2 * PI
        lastToneVolume = target
    }

    fun start() {
        output.start()
        running = true
        player = thread(name = "audio-mixer", isDaemon = true) {
            while (running) {
                output.write(mix(nowMs()) ?: SILENCE)
            }
        }
    }

    override fun close() {
        running = false
        // Let the current write finish (at most one frame) before closing the speaker under it.
        player?.join(100)
        output.close()
    }

    private companion object {
        val SILENCE = ByteArray(AudioSpec.FRAME_BYTES)

        /** The beep's pitch, close to a classic Morse sidetone. */
        const val TONE_HZ = 700.0
        const val TONE_PEAK = 6000.0
        const val TONE_STEP = 2 * PI * TONE_HZ / AudioSpec.SAMPLE_RATE

        /** The clock push and mix share. */
        fun nowMs() = System.nanoTime() / 1_000_000
    }
}
