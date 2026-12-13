package wifiwalkie.desktop

import java.net.InetAddress
import java.net.UnknownHostException
import java.util.prefs.Preferences
import wifiwalkie.core.Channels
import wifiwalkie.core.Names
import wifiwalkie.core.WalkieSettings

/** What the desktop program remembers between runs. */
object Settings : WalkieSettings {
    private val prefs = Preferences.userNodeForPackage(Settings::class.java)

    /** The callsign; the computer's name until it's changed. */
    override var name: String
        get() = prefs.get("name", null) ?: computerName()
        set(value) = prefs.put("name", value)

    /** The channel used last, or the first one. */
    override var channel: Int
        get() = prefs.getInt("channel", Channels.FIRST).takeIf(Channels::isValid) ?: Channels.FIRST
        set(value) = prefs.putInt("channel", value)

    override var oneTalkerAtATime: Boolean
        get() = prefs.getBoolean("oneTalkerAtATime", false)
        set(value) = prefs.putBoolean("oneTalkerAtATime", value)

    private fun computerName(): String = try {
        Names.clean(InetAddress.getLocalHost().hostName).ifEmpty { "Desktop" }
    } catch (e: UnknownHostException) {
        "Desktop"
    }
}
