package wifiwalkie.desktop.ui

import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingUtilities
import javax.swing.Timer
import wifiwalkie.core.PeerView

/**
 * One peer: a talking light, their name (lit while they key Morse), their current
 * Morse message, a muted mark and their ping.
 *
 * A click calls [onOpen] (the Morse history); holding the button down for half a
 * second, or a right-click, calls [onToggleMute].
 */
class PeerCard(peer: PeerView, onOpen: () -> Unit, onToggleMute: () -> Unit) : JPanel(BorderLayout(10, 0)) {
    init {
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Color(0x44, 0x44, 0x44)),
            BorderFactory.createEmptyBorder(8, 8, 8, 8),
        )
        maximumSize = Dimension(Int.MAX_VALUE, 44)
        alignmentX = LEFT_ALIGNMENT

        val light = JLabel(if (peer.talking) "●" else "○").apply {
            foreground = if (peer.talking) TALKING else Color.GRAY
        }
        val name = JLabel(peer.name.ifBlank { "…" }).apply {
            font = font.deriveFont(Font.BOLD, 14f)
            isOpaque = peer.keying
            background = KEYING
            foreground = if (peer.keying) Color.WHITE else Color(0xE6, 0xE6, 0xE6)
            border = BorderFactory.createEmptyBorder(2, 6, 2, 6)
        }
        val left = JPanel(BorderLayout(6, 0)).apply {
            isOpaque = false
            add(light, BorderLayout.WEST)
            add(name, BorderLayout.CENTER)
        }
        val details = listOfNotNull(if (peer.muted) "muted" else null, peer.pingMs?.let { "$it ms" })
        val right = JLabel(details.joinToString("  ·  ")).apply { foreground = Color.GRAY }

        add(left, BorderLayout.WEST)
        add(NewestTextLabel(peer.morse), BorderLayout.CENTER)
        add(right, BorderLayout.EAST)
        toolTipText = "Click for Morse history · hold or right-click to ${if (peer.muted) "unmute" else "mute"} their beep"

        val clicks = object : MouseAdapter() {
            private var longPressed = false
            private val holdTimer = Timer(LONG_PRESS_MS) {
                longPressed = true
                onToggleMute()
            }.apply { isRepeats = false }

            override fun mousePressed(event: MouseEvent) {
                longPressed = false
                if (SwingUtilities.isLeftMouseButton(event)) holdTimer.restart()
            }

            override fun mouseReleased(event: MouseEvent) {
                holdTimer.stop()
                when {
                    SwingUtilities.isRightMouseButton(event) -> onToggleMute()
                    SwingUtilities.isLeftMouseButton(event) && !longPressed && contains(event.point) -> onOpen()
                }
            }
        }
        addMouseListener(clicks)
    }

    /** One line of text that, when too long, shows its newest end with "…" on the left. */
    private class NewestTextLabel(private val text: String) : JComponent() {
        init {
            font = Font(Font.MONOSPACED, Font.PLAIN, 14)
            preferredSize = Dimension(60, 20)
        }

        override fun paintComponent(graphics: Graphics) {
            if (text.isEmpty()) return
            val g = graphics as Graphics2D
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.font = font
            g.color = Color(0x64, 0xB5, 0xF6)
            val metrics = g.fontMetrics
            var shown = text
            if (metrics.stringWidth(shown) > width) {
                var start = 0
                while (start < text.length && metrics.stringWidth("…" + text.substring(start)) > width) start++
                shown = "…" + text.substring(start)
            }
            g.drawString(shown, 0, (height - metrics.height) / 2 + metrics.ascent)
        }
    }

    private companion object {
        const val LONG_PRESS_MS = 500
        val TALKING = Color(0x66, 0xBB, 0x6A)
        val KEYING = Color(0x15, 0x65, 0xC0)
    }
}
