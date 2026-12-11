package wifiwalkie.desktop

import java.awt.GraphicsEnvironment
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException
import javax.swing.SwingUtilities
import kotlin.system.exitProcess
import wifiwalkie.core.AudioFlags
import wifiwalkie.core.Channels
import wifiwalkie.core.PeerInfo
import wifiwalkie.core.PushToTalk
import wifiwalkie.core.Session
import wifiwalkie.core.UdpTransport

const val USAGE = "Usage: wifi-walkie"

/** Until the channel prompt arrives. */
private const val CHANNEL = 1

fun main(args: Array<String>) {
    if (args.isNotEmpty()) fail(USAGE)
    if (GraphicsEnvironment.isHeadless()) fail("This program needs a desktop to open its window.")

    println("Wi-fi Walkie")
    println("Network:  ${NetworkInfo.networkName() ?: "unknown"}")
    println("Local IP: ${NetworkInfo.localIp() ?: "unknown"}")
    val all = NetworkInfo.allIpv4()
    if (all.size > 1) println("          (all addresses: ${all.joinToString(", ")})")
    println()

    val peer = promptPeer()

    val transport = try {
        UdpTransport(CHANNEL)
    } catch (e: BindException) {
        fail("Port ${Channels.PORT} is already in use. Is another copy running?")
    }

    println()
    println("On channel $CHANNEL, port ${Channels.PORT}.")
    println("Click the window, then hold SPACE to talk or M for Morse. Close the window or press Ctrl+C to stop.")

    SwingUtilities.invokeLater {
        val window = SignalWindow("Wi-fi Walkie: channel $CHANNEL")
        val audio = DesktopAudio(onPeerTalking = window::setPeerTalking)
        val session = Session(transport, BothListeners(window, audio), InetAddress.getLocalHost().hostName)
        val talk = audio.microphone?.let { mic -> PushToTalk(mic) { pcm, start -> session.sendAudio(pcm, AudioFlags(start)) } }
        window.setMicAvailable(talk != null)
        window.onLocalSignal = session::setLocalSignal
        window.onTalk = { talk?.setTalking(it) }
        window.show()
        audio.start()
        session.start()
        peer?.let { session.join(InetSocketAddress(it, Channels.PORT)) }
    }
}

/** Passes every [Session] event to both the window and the audio. */
private class BothListeners(private val first: Session.Listener, private val second: Session.Listener) : Session.Listener {
    override fun onPeersChanged(peers: List<PeerInfo>) {
        first.onPeersChanged(peers)
        second.onPeersChanged(peers)
    }

    override fun onPeerSignalChanged(peerId: Int, on: Boolean) {
        first.onPeerSignalChanged(peerId, on)
        second.onPeerSignalChanged(peerId, on)
    }

    override fun onPeerAudio(peerId: Int, sequence: Int, flags: AudioFlags, pcm: ByteArray) {
        first.onPeerAudio(peerId, sequence, flags, pcm)
        second.onPeerAudio(peerId, sequence, flags, pcm)
    }
}

/** Null to wait for others to find this computer. */
private fun promptPeer(): InetAddress? {
    while (true) {
        val text = prompt("IP of someone already on the channel (Enter to wait): ")
        if (text.isEmpty()) return null
        try {
            return InetAddress.getByName(text)
        } catch (e: UnknownHostException) {
            println("Couldn't find \"$text\". Enter an address like 192.168.1.20.")
        }
    }
}

private fun prompt(message: String): String {
    print(message)
    System.out.flush()
    return readlnOrNull()?.trim() ?: exitProcess(0)
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}
