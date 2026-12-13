package wifiwalkie.core

import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Plays everyone's voice through one speaker. Each peer gets its own
 * [PlayoutBuffer]; every 20 ms the mixer takes the next frame from each and adds
 * them together. [AudioOutput.write] blocking is what paces the loop.
 *
 * While [muted] (half duplex, when you're transmitting), nothing is heard, but
 * every buffer keeps playing silently so it stays in time.
 *
 * [onTalkingChanged] follows each peer's playback (muted or not), and is called
 * on the mixer's thread.
 */
class AudioMixer(
    private val output: AudioOutput,
    private val config: PlayoutConfig = PlayoutConfig(),
    private val onTalkingChanged: (peerId: Int, talking: Boolean) -> Unit = { _, _ -> },
) : Closeable {

    /** Silences every voice, like a walkie-talkie while you transmit. */
    @Volatile var muted = false

    private val buffers = ConcurrentHashMap<Int, PlayoutBuffer>()
    private val talking: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    @Volatile private var running = false
    private var player: Thread? = null

    /** True while any peer's voice is playing. */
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

        val heard = if (muted) emptyList() else frames
        if (heard.isEmpty()) return null

        val mixed = IntArray(AudioSpec.SAMPLES_PER_FRAME)
        for ((_, frame) in heard) {
            for (i in 0 until minOf(mixed.size, frame.size / 2)) {
                mixed[i] += (frame[2 * i].toInt() and 0xFF) or (frame[2 * i + 1].toInt() shl 8)
            }
        }
        val out = ByteArray(AudioSpec.FRAME_BYTES)
        for (i in mixed.indices) {
            val sample = mixed[i].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[2 * i] = sample.toByte()
            out[2 * i + 1] = (sample shr 8).toByte()
        }
        return out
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


        /** The clock push and mix share. */
        fun nowMs() = System.nanoTime() / 1_000_000
    }
}
