package wifiwalkie.desktop

import java.io.Closeable
import wifiwalkie.core.AudioFlags
import wifiwalkie.core.AudioInput
import wifiwalkie.core.AudioMixer
import wifiwalkie.core.PeerInfo
import wifiwalkie.core.Session

/**
 * The desktop's microphone and speaker. Everyone's audio is mixed by an
 * [AudioMixer] into the speaker; [onTalkingChanged] follows what's actually playing.
 *
 * Either device may be missing. Then a warning is printed and that half is off,
 * and everything else (including Morse) still works.
 */
class DesktopAudio(onTalkingChanged: (peerId: Int, talking: Boolean) -> Unit) : Session.Listener, Closeable {

    /** Null if there's no usable microphone. */
    val microphone: AudioInput? = open("microphone") { JavaSoundInput() }

    private val mixer: AudioMixer? = open("speaker") { JavaSoundOutput() }?.let { AudioMixer(it, onTalkingChanged = onTalkingChanged) }

    /** Hear only the first person talking, like a real walkie. */
    var oneTalkerAtATime: Boolean
        get() = mixer?.oneTalkerAtATime ?: false
        set(value) { mixer?.oneTalkerAtATime = value }

    fun start() {
        mixer?.start()
    }

    override fun onPeersChanged(peers: List<PeerInfo>) {
        mixer?.retainPeers(peers.map { it.id }.toSet())
    }

    override fun onPeerAudio(peerId: Int, sequence: Int, flags: AudioFlags, pcm: ByteArray) {
        mixer?.push(peerId, sequence, flags, pcm)
    }

    override fun close() {
        microphone?.close()
        mixer?.close()
    }

    private fun <T> open(name: String, create: () -> T): T? = try {
        create()
    } catch (e: Exception) {
        System.err.println("Warning: couldn't open the $name (${e.message}). Continuing without it.")
        null
    }
}
