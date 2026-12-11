package wifiwalkie.desktop

import java.util.prefs.Preferences
import wifiwalkie.core.Channels

/** What the desktop program remembers between runs. */
object Settings {
    private val prefs = Preferences.userNodeForPackage(Settings::class.java)

    var name: String?
        get() = prefs.get("name", null)
        set(value) = if (value == null) prefs.remove("name") else prefs.put("name", value)

    /** The channel used last, or the first one. */
    var channel: Int
        get() = prefs.getInt("channel", Channels.FIRST).takeIf(Channels::isValid) ?: Channels.FIRST
        set(value) = prefs.putInt("channel", value)
}
