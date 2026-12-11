package wifiwalkie.core

import java.io.Closeable

/**
 * Sends the microphone while talking. [send] is usually [Session.sendAudio].
 *
 * The first frame of each press is flagged as the start of a transmission, and
 * releasing sends one more frame, with no audio, flagged as the end. Together
 * they let listeners show exactly when someone is talking.
 */
class PushToTalk(
    private val input: AudioInput,
    private val send: (pcm: ByteArray, flags: AudioFlags) -> Unit,
) : Closeable {

    @Volatile var talking = false
        private set

    @Synchronized
    fun setTalking(on: Boolean) {
        if (on == talking) return
        talking = on
        if (on) {
            var first = true
            input.start { frame ->
                send(frame, if (first) AudioFlags.START_FRAME else AudioFlags.MIDDLE_FRAME)
                first = false
            }
        } else {
            input.stop()
            send(ByteArray(0), AudioFlags.END_FRAME)
        }
    }

    override fun close() = input.close()
}
