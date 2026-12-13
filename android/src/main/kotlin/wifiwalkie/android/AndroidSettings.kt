package wifiwalkie.android

import android.content.Context
import android.os.Build
import android.provider.Settings
import wifiwalkie.core.Channels
import wifiwalkie.core.Names
import wifiwalkie.core.WalkieSettings

/** What the app remembers between launches. */
class AndroidSettings(private val context: Context) : WalkieSettings {
    private val prefs = context.getSharedPreferences("walkie", Context.MODE_PRIVATE)

    /** The callsign; the phone's name until it's changed. */
    override var name: String
        get() = prefs.getString("name", null) ?: deviceName()
        set(value) = prefs.edit().putString("name", value).apply()

    /** The channel used last, or the first one. */
    override var channel: Int
        get() = prefs.getInt("channel", Channels.FIRST).takeIf(Channels::isValid) ?: Channels.FIRST
        set(value) = prefs.edit().putInt("channel", value).apply()

    override var oneTalkerAtATime: Boolean
        get() = prefs.getBoolean("oneTalkerAtATime", false)
        set(value) = prefs.edit().putBoolean("oneTalkerAtATime", value).apply()

    /** The phone's name from its settings, such as "moto g stylus 5G (2022)". */
    private fun deviceName(): String {
        val fromSettings = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        return Names.clean(fromSettings ?: Build.MODEL).ifEmpty { "Phone" }
    }
}
