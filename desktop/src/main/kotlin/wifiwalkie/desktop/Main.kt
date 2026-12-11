package wifiwalkie.desktop

import java.awt.GraphicsEnvironment
import java.net.BindException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException
import javax.swing.SwingUtilities
import kotlin.system.exitProcess
import wifiwalkie.core.AudioFlags
import wifiwalkie.core.Channels
import wifiwalkie.core.JoinCode
import wifiwalkie.core.Names
import wifiwalkie.core.PeerInfo
import wifiwalkie.core.PushToTalk
import wifiwalkie.core.Session
import wifiwalkie.core.UdpTransport

const val USAGE = """Usage: wifi-walkie

Asks for your name and a channel (both remembered), and optionally a join code
or the IP address of someone already on the channel."""

fun main(args: Array<String>) {
    if (args.isNotEmpty()) fail(USAGE)
    if (GraphicsEnvironment.isHeadless()) fail("This program needs a desktop to open its window.")

    println("Wi-fi Walkie")
    println("Network:  ${NetworkInfo.networkName() ?: "unknown"}")
    val localIp = NetworkInfo.localIp()
    println("Local IP: ${localIp ?: "unknown"}")
    val all = NetworkInfo.allIpv4()
    if (all.size > 1) println("          (all addresses: ${all.joinToString(", ")})")
    println()

    val name = promptName(Settings.name ?: defaultName())
    val join = promptJoin()
    val channel = join?.channel ?: promptChannel(Settings.channel)
    Settings.name = name
    Settings.channel = channel

    val joinCode = (localIp?.let(InetAddress::getByName) as? Inet4Address)?.let { JoinCode.encode(it, channel) }
    val transport = try {
        UdpTransport(channel)
    } catch (e: BindException) {
        fail("Port ${Channels.PORT} is already in use. Is another copy running?")
    }

    println()
    println("On channel $channel as $name. Your join code: ${joinCode ?: "none"}")
    println("Click the window, then hold SPACE to talk or M for Morse. Close the window or press Ctrl+C to stop.")

    SwingUtilities.invokeLater {
        val window = SignalWindow(channel, name, joinCode)
        val audio = DesktopAudio(onTalkingChanged = window::setPeerTalking)
        val session = Session(transport, BothListeners(window, audio), name)
        val talk = audio.microphone?.let { PushToTalk(it, session::sendAudio) }
        window.setMicAvailable(talk != null)
        window.onLocalSignal = session::setLocalSignal
        window.onTalk = { talk?.setTalking(it) }
        // Closing the window or Ctrl+C: say Bye, so everyone drops us at once.
        Runtime.getRuntime().addShutdownHook(Thread { session.close() })
        window.show()
        audio.start()
        session.start()
        join?.let { session.join(it.address) }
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

/** Someone to say hello to, and the channel if it came from a join code. */
private class Join(val address: InetSocketAddress, val channel: Int?)

private fun defaultName(): String = try {
    Names.clean(InetAddress.getLocalHost().hostName).ifEmpty { "Desktop" }
} catch (e: UnknownHostException) {
    "Desktop"
}

private fun promptName(current: String): String {
    val text = prompt("Your name [$current]: ")
    return Names.clean(text).ifEmpty { current }
}

/** Null to wait for others to find this computer. */
private fun promptJoin(): Join? {
    while (true) {
        val text = prompt("Join code or IP of someone on the channel (Enter to skip): ")
        if (text.isEmpty()) return null
        when (val code = JoinCode.decode(text)) {
            is JoinCode.Result.Valid -> {
                println("That's channel ${code.channel}, at ${code.ipv4.hostAddress}.")
                return Join(InetSocketAddress(code.ipv4, Channels.PORT), code.channel)
            }
            JoinCode.Result.Typo -> println("That code has a typo. Check each letter and try again.")
            JoinCode.Result.Invalid -> try {
                return Join(InetSocketAddress(InetAddress.getByName(text), Channels.PORT), null)
            } catch (e: UnknownHostException) {
                println("\"$text\" isn't a join code (like KQM-TRB-XAZ) or an address (like 192.168.1.20).")
            }
        }
    }
}

private fun promptChannel(current: Int): Int {
    while (true) {
        val text = prompt("Channel ${Channels.FIRST}-${Channels.LAST} [$current]: ")
        if (text.isEmpty()) return current
        val channel = text.toIntOrNull()
        if (channel != null && Channels.isValid(channel)) return channel
        println("Pick a channel from ${Channels.FIRST} to ${Channels.LAST}.")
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
