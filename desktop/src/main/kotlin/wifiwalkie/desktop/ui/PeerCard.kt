package wifiwalkie.desktop.ui

import java.awt.BorderLayout
import java.awt.Color
import java.awt.Cursor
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
 * Morse, a muted mark and their ping.
 *
 * Clicking their Morse opens its history, if they've sent any. Holding the
 * mouse down for half a second anywhere on the card, or right-clicking, mutes
 * or unmutes their beep.
 */
class PeerCard(peer: PeerView, onOpenHistory: () -> Unit, onToggleMute: () -> Unit) : JPanel(BorderLayout(10, 0)) {
    init {
        background = Look.BACKGROUND
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Look.LINE),
            BorderFactory.createEmptyBorder(10, Look.GAP, 10, Look.GAP),
        )
        maximumSize = Dimension(Int.MAX_VALUE, 46)
        alignmentX = LEFT_ALIGNMENT

        val light = JLabel(if (peer.talking) "●" else "○").apply {
            foreground = if (peer.talking) Look.TALKING_LIGHT else Look.MUTED
        }
        val name = JLabel(peer.name.ifBlank { "…" }).apply {
            font = font.deriveFont(Font.BOLD, 14f)
            isOpaque = peer.keying
            background = Look.MORSE
            foreground = Color.WHITE
            border = BorderFactory.createEmptyBorder(2, 6, 2, 6)
        }
        val left = JPanel(BorderLayout(8, 0)).apply {
            isOpaque = false
            add(light, BorderLayout.WEST)
            add(name, BorderLayout.CENTER)
        }
        val details = listOfNotNull(if (peer.muted) "muted" else null, peer.pingMs?.let { "$it ms" })
        val right = JLabel(details.joinToString("  ·  ")).apply { foreground = Look.MUTED }

        val morse = NewestTextLabel(
            text = peer.morse.ifEmpty { if (peer.hasMorseHistory) "history ›" else "" },
            placeholder = peer.morse.isEmpty(),
        )
        add(left, BorderLayout.WEST)
        add(morse, BorderLayout.CENTER)
        add(right, BorderLayout.EAST)

        val muteHint = "Hold or right-click to ${if (peer.muted) "unmute" else "mute"} their beep"
        toolTipText = muteHint
        addMouseListener(PressHandler(onClick = null, onHold = onToggleMute))
        // Their Morse is the only place a click opens the history, and only if there's history to open.
        morse.addMouseListener(PressHandler(onClick = if (peer.hasMorseHistory) onOpenHistory else null, onHold = onToggleMute))
        if (peer.hasMorseHistory) {
            morse.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            morse.toolTipText = "Click for their Morse history · $muteHint"
        }
    }

    /** A click calls [onClick] (if any); holding for half a second or right-clicking calls [onHold]. */
    private class PressHandler(private val onClick: (() -> Unit)?, private val onHold: () -> Unit) : MouseAdapter() {
        private var held = false
        private val holdTimer = Timer(LONG_PRESS_MS) {
            held = true
            onHold()
        }.apply { isRepeats = false }

        override fun mousePressed(event: MouseEvent) {
            held = false
            if (SwingUtilities.isLeftMouseButton(event)) holdTimer.restart()
        }

        override fun mouseReleased(event: MouseEvent) {
            holdTimer.stop()
            val inside = event.component.contains(event.point)
            when {
                SwingUtilities.isRightMouseButton(event) -> onHold()
                SwingUtilities.isLeftMouseButton(event) && !held && inside -> onClick?.invoke()
            }
        }
    }

    /** One line of text that, when too long, shows its newest end with "…" on the left. */
    private class NewestTextLabel(private val text: String, private val placeholder: Boolean) : JComponent() {
        init {
            font = Font(Font.MONOSPACED, Font.PLAIN, if (placeholder) 12 else 15)
            preferredSize = Dimension(60, 20)
        }

        override fun paintComponent(graphics: Graphics) {
            if (text.isEmpty()) return
            val g = graphics as Graphics2D
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.font = font
            g.color = if (placeholder) Look.MUTED else Look.MORSE_TEXT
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
    }
}
