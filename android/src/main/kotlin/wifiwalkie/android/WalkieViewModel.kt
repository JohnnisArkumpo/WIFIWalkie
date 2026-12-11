package wifiwalkie.android

import android.app.Application
import android.net.wifi.WifiManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import wifiwalkie.core.AudioFlags
import wifiwalkie.core.AudioMixer
import wifiwalkie.core.Channels
import wifiwalkie.core.JoinCode
import wifiwalkie.core.Names
import wifiwalkie.core.PeerInfo
import wifiwalkie.core.PushToTalk
import wifiwalkie.core.Session
import wifiwalkie.core.UdpTransport
import wifiwalkie.core.morse.GroupMorse

/**
 * Owns the call and the audio, so they survive screen rotation. The screens only
 * read [state] and call these methods.
 */
class WalkieViewModel(application: Application) : AndroidViewModel(application), Session.Listener {

    /** Everything the screens show. */
    data class State(
        val onCall: Boolean = false,
        val name: String = "",
        val channel: Int = Channels.FIRST,
        val peers: List<PeerInfo> = emptyList(),
        val talkingPeers: Set<Int> = emptySet(),     // whose voice is playing
        val keyingPeers: Set<Int> = emptySet(),      // who's holding their Morse key
        val morseLines: List<String> = emptyList(),  // received Morse, labeled by sender
        val localOn: Boolean = false,
        val talking: Boolean = false,
        val oneTalkerAtATime: Boolean = false,
        val error: String? = null,
    ) {
        /** In one-talker mode, Talk waits while someone else is talking. */
        val talkBlocked: Boolean get() = oneTalkerAtATime && talkingPeers.isNotEmpty() && !talking
    }

    private val settings = AndroidSettings(application)
    private val _state = MutableStateFlow(
        State(name = settings.name, channel = settings.channel, oneTalkerAtATime = settings.oneTalkerAtATime),
    )
    val state: StateFlow<State> = _state.asStateFlow()

    private val vibration = VibrationOutput(application)

    /** Many phones drop multicast (how peers find each other) unless an app holds this while it needs it. */
    private val multicastLock = application.getSystemService(WifiManager::class.java)
        .createMulticastLock("wifi-walkie")
        .apply { setReferenceCounted(false) }
    private val morse = GroupMorse()

    @Volatile private var session: Session? = null
    @Volatile private var mixer: AudioMixer? = null
    private var pushToTalk: PushToTalk? = null
    private var morseTicker: Job? = null
    private var starting = false

    /** This phone's join code for [channel], or null if it has no IPv4 address. */
    fun joinCode(channel: Int): String? {
        val ip = AndroidNetworkInfo.localIp(getApplication())?.let(InetAddress::getByName) as? Inet4Address ?: return null
        return JoinCode.encode(ip, channel)
    }

    fun setName(name: String) {
        val clean = Names.clean(name)
        _state.update { it.copy(name = name.take(Names.MAX_LENGTH)) }
        if (clean.isNotEmpty()) {
            settings.name = clean
            session?.setName(clean)
        }
    }

    /** Only on the start screen; changing channel means leaving the call. */
    fun setChannel(channel: Int) {
        if (!Channels.isValid(channel)) return
        settings.channel = channel
        _state.update { it.copy(channel = channel, error = null) }
    }

    fun setOneTalkerAtATime(on: Boolean) {
        settings.oneTalkerAtATime = on
        mixer?.oneTalkerAtATime = on
        _state.update { it.copy(oneTalkerAtATime = on) }
    }

    /**
     * Goes on the channel. [joinText] is optional: a join code (which also picks the
     * channel) or the IP address of someone already on it.
     */
    fun start(joinText: String) {
        if (session != null || starting) return
        val text = joinText.trim()
        var channel = _state.value.channel
        var lookUp: String? = null
        var joinAddress: InetAddress? = null
        if (text.isNotEmpty()) {
            when (val code = JoinCode.decode(text)) {
                is JoinCode.Result.Valid -> {
                    channel = code.channel
                    joinAddress = code.ipv4
                    setChannel(channel)
                }
                JoinCode.Result.Typo -> {
                    _state.update { it.copy(error = "That join code has a typo. Check each letter.") }
                    return
                }
                JoinCode.Result.Invalid -> lookUp = text
            }
        }
        val name = Names.clean(_state.value.name).ifEmpty { settings.name }
        starting = true
        // Looking up an address and opening the port are network work, which Android forbids on the main thread.
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val address = joinAddress ?: lookUp?.let(InetAddress::getByName)
                val transport = UdpTransport(channel)
                // Show the call screen before starting, so an instant reply isn't overwritten.
                _state.update { it.copy(onCall = true, name = name, peers = emptyList(), talkingPeers = emptySet(), keyingPeers = emptySet(), morseLines = emptyList(), error = null) }
                multicastLock.acquire()
                startPlayback()
                startMorseTicker()
                session = Session(transport, this@WalkieViewModel, name).also { session ->
                    session.start()
                    address?.let { session.join(InetSocketAddress(it, Channels.PORT)) }
                }
            } catch (e: UnknownHostException) {
                _state.update { it.copy(error = "\"$text\" isn't a join code (like KQM-TRB-XAZ) or an address (like 192.168.1.20).") }
            } catch (e: IOException) {
                _state.update { it.copy(onCall = false, error = "Couldn't open port ${Channels.PORT}: ${e.message}") }
            } finally {
                launch(Dispatchers.Main) { starting = false }
            }
        }
    }

    /** Everyone's audio is mixed into the loudspeaker. Without a speaker, Morse still works. */
    private fun startPlayback() {
        try {
            mixer = AudioMixer(AndroidAudioOutput()) { peerId, talking ->
                _state.update { it.copy(talkingPeers = if (talking) it.talkingPeers + peerId else it.talkingPeers - peerId) }
            }.also {
                it.oneTalkerAtATime = _state.value.oneTalkerAtATime
                it.start()
            }
        } catch (e: Exception) {
            _state.update { it.copy(error = "Couldn't open the speaker: ${e.message}") }
        }
    }

    /** Letter and word gaps only show up as time passes, so the decoders are checked often. */
    private fun startMorseTicker() {
        morseTicker = viewModelScope.launch {
            while (isActive) {
                if (morse.tick()) showMorse()
                delay(30)
            }
        }
    }

    fun setLocalSignal(on: Boolean) {
        _state.update { it.copy(localOn = on) }
        session?.setLocalSignal(on)
    }

    /** Push-to-talk. The screen asks for the microphone permission before the first call. */
    fun setTalking(on: Boolean) {
        val session = session ?: return
        if (on && _state.value.talkBlocked) return
        if (on && pushToTalk == null) {
            pushToTalk = try {
                PushToTalk(AndroidAudioInput(getApplication()), session::sendAudio)
            } catch (e: Exception) {
                _state.update { it.copy(error = "Couldn't open the microphone: ${e.message}") }
                return
            }
        }
        val talk = pushToTalk ?: return
        if (!on && !talk.talking) return
        talk.setTalking(on)
        _state.update { it.copy(talking = on) }
    }

    /** Leaves the channel, telling everyone at once. */
    fun leave() {
        pushToTalk?.close()
        pushToTalk = null
        morseTicker?.cancel()
        morseTicker = null
        val closing = session
        session = null
        // Closing sends Bye, which is network work. A plain thread, because this also runs as the view model is destroyed.
        if (closing != null) thread(name = "leave") { closing.close() }
        mixer?.close()
        if (multicastLock.isHeld) multicastLock.release()
        mixer = null
        morse.updatePeers(emptyList())
        vibration.setStrength(0.0)
        _state.update { State(name = it.name, channel = it.channel, oneTalkerAtATime = it.oneTalkerAtATime) }
    }

    override fun onPeersChanged(peers: List<PeerInfo>) {
        mixer?.retainPeers(peers.map { it.id }.toSet())
        morse.updatePeers(peers)
        val present = peers.map { it.id }.toSet()
        _state.update {
            it.copy(
                peers = peers.sortedBy { peer -> peer.name.lowercase() },
                talkingPeers = it.talkingPeers intersect present,
                keyingPeers = it.keyingPeers intersect present,
            )
        }
        vibration.setStrength(morse.buzzStrength(peers.size))
        showMorse()
    }

    override fun onPeerSignalChanged(peerId: Int, on: Boolean) {
        val changed = morse.setSignal(peerId, on)
        _state.update { it.copy(keyingPeers = if (on) it.keyingPeers + peerId else it.keyingPeers - peerId) }
        vibration.setStrength(morse.buzzStrength(_state.value.peers.size))
        if (changed) showMorse()
    }

    override fun onPeerAudio(peerId: Int, sequence: Int, flags: AudioFlags, pcm: ByteArray) {
        mixer?.push(peerId, sequence, flags, pcm)
    }

    private fun showMorse() {
        val lines = morse.transcript().takeLast(MORSE_LINES_SHOWN)
        _state.update { it.copy(morseLines = lines) }
    }

    override fun onCleared() = leave()

    private companion object {
        const val MORSE_LINES_SHOWN = 4
    }
}
