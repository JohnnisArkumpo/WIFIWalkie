package wifiwalkie.desktop.ui

import java.awt.BasicStroke
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.RoundRectangle2D
import javax.swing.JComponent
import wifiwalkie.core.JoinCode

/**
 * Nine letter places in three groups, with the two dashes always shown between
 * them. Typing fills them with letters (anything else is ignored), Backspace
 * removes the last, Ctrl+V pastes a code, and Enter calls [onSubmit].
 */
class CodeEntry(private val onChange: (String) -> Unit, private val onSubmit: () -> Unit) : JComponent() {
    var letters = ""
        private set

    var error = false
        set(value) { field = value; repaint() }

    private val font = Look.MONO_BOLD.deriveFont(26f)

    init {
        isFocusable = true
        cursor = Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR)
        preferredSize = Dimension(PAD * 2 + SLOT * JoinCode.LETTERS + DASH * 2, 52)
        maximumSize = preferredSize
        addMouseListener(object : MouseAdapter() {
            override fun mousePressed(event: MouseEvent) {
                requestFocusInWindow()
            }
        })
        addFocusListener(object : FocusAdapter() {
            override fun focusGained(event: FocusEvent) = repaint()
            override fun focusLost(event: FocusEvent) = repaint()
        })
        addKeyListener(object : KeyAdapter() {
            override fun keyTyped(event: KeyEvent) {
                if (event.isControlDown) return
                set(letters + event.keyChar)
            }

            override fun keyPressed(event: KeyEvent) {
                when {
                    event.keyCode == KeyEvent.VK_BACK_SPACE -> set(letters.dropLast(1))
                    event.keyCode == KeyEvent.VK_ENTER -> onSubmit()
                    event.keyCode == KeyEvent.VK_V && (event.isControlDown || event.isMetaDown) -> paste()
                }
            }
        })
    }

    private fun paste() {
        val text = try {
            Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
        } catch (e: Exception) {
            null
        } ?: return
        set(letters + text)
    }

    private fun set(typed: String) {
        val next = JoinCode.lettersOf(typed)
        if (next == letters) return
        letters = next
        repaint()
        onChange(next)
    }

    override fun paintComponent(graphics: Graphics) {
        val g = graphics.create() as Graphics2D
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        val box = RoundRectangle2D.Double(0.5, 0.5, width - 1.0, height - 1.0, Look.CORNER.toDouble(), Look.CORNER.toDouble())
        g.color = Look.DISPLAY
        g.fill(box)
        g.color = when {
            error -> Look.ERROR
            isFocusOwner -> Look.MORSE_TEXT
            else -> Look.CONTROL
        }
        g.stroke = BasicStroke(1f)
        g.draw(box)

        g.font = font
        val metrics = g.fontMetrics
        val baseline = (height + metrics.ascent - metrics.descent) / 2
        var x = PAD
        for (i in 0 until JoinCode.LETTERS) {
            if (i == 3 || i == 6) {
                g.color = Look.MUTED
                g.drawString("-", x + (DASH - metrics.stringWidth("-")) / 2, baseline)
                x += DASH
            }
            val letter = letters.getOrNull(i)
            if (letter != null) {
                g.color = Look.CONTROL_TEXT
                g.drawString("$letter", x + (SLOT - metrics.charWidth(letter)) / 2, baseline)
            } else if (i == letters.length && isFocusOwner) {
                g.color = Look.MORSE_TEXT
                g.fillRect(x + SLOT / 2 - 1, (height - 28) / 2, 2, 28)
            }
            x += SLOT
        }
        g.dispose()
    }

    private companion object {
        const val SLOT = 24
        const val DASH = 20
        const val PAD = 12
    }
}
