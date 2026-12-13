package wifiwalkie.desktop

import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * On a high-resolution Linux screen, makes Java draw the whole window larger.
 *
 * Windows and macOS tell Java their display scale, but on Linux Java draws at 1x
 * unless told otherwise, while the theme's fonts follow the desktop's scale.
 * That leaves some text huge and everything else tiny. The desktop's scale is in
 * its Xft.dpi setting (96 = 1x, 192 = 2x), so this reads it and sets Java's
 * own scale to match, which keeps every part in proportion.
 *
 * Must run before any window code. Does nothing if a scale was already chosen
 * (GDK_SCALE or -Dsun.java2d.uiScale) or can't be found.
 */
object LinuxScaling {
    fun apply() {
        if (!System.getProperty("os.name").lowercase().contains("linux")) return
        if (System.getProperty("sun.java2d.uiScale") != null || System.getenv("GDK_SCALE") != null) return
        val dpi = xftDpi() ?: return
        // Java on Linux scales by whole steps; 1.5x and up rounds to 2x.
        val scale = (dpi / 96.0).roundToInt()
        if (scale > 1) System.setProperty("sun.java2d.uiScale", "$scale")
    }

    private fun xftDpi(): Double? = try {
        val process = ProcessBuilder("xrdb", "-query").redirectErrorStream(true).start()
        if (!process.waitFor(2, TimeUnit.SECONDS)) {
            process.destroy()
            null
        } else {
            process.inputStream.bufferedReader().readLines()
                .firstOrNull { it.startsWith("Xft.dpi:") }
                ?.substringAfter(':')?.trim()?.toDoubleOrNull()
        }
    } catch (e: Exception) {
        null
    }
}
