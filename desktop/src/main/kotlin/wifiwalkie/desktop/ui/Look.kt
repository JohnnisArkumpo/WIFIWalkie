package wifiwalkie.desktop.ui

import java.awt.Color
import java.awt.Font
import java.awt.GraphicsEnvironment

/**
 * The look shared by every part of the window, matching the phone: one small
 * corner, one spacing step, and a short palette.
 */
object Look {
    const val CORNER = 8   // pixels of arc, about the phone's 4 dp
    const val GAP = 12

    val TITLE_BAR = Color(0x000000)
    val BACKGROUND = Color(0x121212)
    val STRIP = Color(0x1E3A4C)
    val STRIP_TEXT = Color(0xB8CCD6)
    val CONTROL = Color(0x2A3038)
    val CONTROL_HOVER = Color(0x353C46)
    val CONTROL_TEXT = Color(0xECEFF1)
    val LINE = Color(0x2E3338)
    val MUTED = Color(0x8A9299)

    val TALK = Color(0x388E3C)
    val TALKING = Color(0x1B5E20)
    val MORSE = Color(0x1565C0)
    val SENDING = Color(0xE0943A)
    val BLOCKED = Color(0x555B61)
    val TALKING_LIGHT = Color(0x66BB6A)
    val MORSE_TEXT = Color(0x64B5F6)
    val ERROR = Color(0xEF5350)

    val DISPLAY = Color(0x050505)
    val DIGITS = Color(0xFFB000)
    val DIGITS_OFF = Color(0x5C4A1E)
    val GHOST = Color(0x1C1710)

    /** Roboto Mono, a plain sans-serif monospace for codes and Morse; bundled with its license in resources/fonts. */
    val MONO: Font by lazy { load("RobotoMono-Regular.ttf") }
    val MONO_BOLD: Font by lazy { load("RobotoMono-Bold.ttf") }

    /** DSEG7 Classic Bold, bundled with its license in resources/fonts. */
    val SEVEN_SEGMENT: Font by lazy { load("DSEG7Classic-Bold.ttf") }

    private fun load(file: String): Font =
        Look::class.java.getResourceAsStream("/fonts/$file")!!.use { stream ->
            Font.createFont(Font.TRUETYPE_FONT, stream).also {
                GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(it)
            }
        }
}
