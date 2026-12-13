package wifiwalkie.desktop

import com.formdev.flatlaf.FlatDarkLaf
import java.awt.GraphicsEnvironment
import java.net.Inet4Address
import java.net.InetAddress
import javax.swing.SwingUtilities
import javax.swing.UIManager
import kotlin.system.exitProcess
import wifiwalkie.core.AudioSpec
import wifiwalkie.core.BeepPlayer
import wifiwalkie.core.Walkie
import wifiwalkie.desktop.ui.Look

fun main(args: Array<String>) {
    if (args.isNotEmpty()) fail("Usage: wifi-walkie (no options)")
    LinuxScaling.apply()   // before any window code
    if (GraphicsEnvironment.isHeadless()) fail("This program needs a desktop to open its window.")

    println("Wi-Fi Walkie: opening the window. Close it or press Ctrl+C to leave.")
    // FlatLaf's optional native helper triggers a warning on newer Java; the look is the same without it.
    System.setProperty("flatlaf.useNativeLibrary", "false")
    FlatDarkLaf.setup()
    // The same small corner as the phone, on every button and field.
    for (key in listOf("Button.arc", "Component.arc", "TextComponent.arc", "CheckBox.arc")) UIManager.put(key, Look.CORNER)
    val walkie = Walkie(
        settings = Settings,
        openSpeaker = { JavaSoundOutput() },
        // The beep gets its own speaker line with a 40 ms buffer, fed in 5 ms slices, so it keeps up with the lights.
        openBeep = { BeepPlayer(JavaSoundOutput(bufferBytes = AudioSpec.FRAME_BYTES * 2)) },
        openMicrophone = { JavaSoundInput() },
        localIpv4 = { NetworkInfo.localIp()?.let(InetAddress::getByName) as? Inet4Address },
        networkName = NetworkInfo::networkName,
    )
    // Closing the window or Ctrl+C: say Bye, so everyone drops this computer at once.
    Runtime.getRuntime().addShutdownHook(Thread { walkie.close() })
    SwingUtilities.invokeLater {
        WalkieWindow(walkie).show()
        walkie.start()
    }
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}
