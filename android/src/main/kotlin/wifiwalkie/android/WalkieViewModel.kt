package wifiwalkie.android

import android.app.Application
import android.net.wifi.WifiManager
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import wifiwalkie.core.BeepPlayer
import wifiwalkie.core.JoinCode
import wifiwalkie.core.Walkie
import wifiwalkie.core.WalkieState

/**
 * Keeps the [Walkie] alive across screen rotation and hands its state to the
 * screen. Everything else is in `core`.
 */
class WalkieViewModel(application: Application) : AndroidViewModel(application) {

    /** Many phones drop multicast (how peers find each other) unless an app holds this. */
    private val multicastLock = application.getSystemService(WifiManager::class.java)
        .createMulticastLock("wifi-walkie")
        .apply { setReferenceCounted(false) }

    private val walkie = Walkie(
        settings = AndroidSettings(application),
        openSpeaker = { AndroidAudioOutput() },
        openBeep = { AndroidBeepOutput(application).let { BeepPlayer(it, it.sampleRate) } },
        openMicrophone = { AndroidAudioInput(application) },
        localIpv4 = { AndroidNetworkInfo.localIpv4(application) },
        networkName = { AndroidNetworkInfo.wifiName(application) },
    )

    private val _state = MutableStateFlow(walkie.state)
    val state: StateFlow<WalkieState> = _state.asStateFlow()

    init {
        walkie.onChange = { _state.value = it }
        multicastLock.acquire()
        walkie.start()
    }

    fun connect() = walkie.connect()
    fun disconnect() = walkie.disconnect()
    fun setChannel(channel: Int) = walkie.setChannel(channel)
    fun rename(name: String) = walkie.rename(name)
    fun join(code: String): JoinCode.Result = walkie.join(code)
    fun setMorseMode(on: Boolean) = walkie.setMorseMode(on)
    fun setPressed(down: Boolean) = walkie.setPressed(down)
    fun setHalfDuplex(on: Boolean) = walkie.setHalfDuplex(on)
    fun toggleMute(peerId: Int) = walkie.toggleMute(peerId)
    fun morseHistory(peerId: Int): List<String> = walkie.morseHistory(peerId)

    /** After location permission is granted, so the network name can show. */
    fun refreshNetwork() = walkie.refreshNetwork()

    override fun onCleared() {
        walkie.close()
        if (multicastLock.isHeld) multicastLock.release()
    }
}
