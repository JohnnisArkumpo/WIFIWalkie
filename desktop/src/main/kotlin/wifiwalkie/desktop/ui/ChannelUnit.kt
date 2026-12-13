package wifiwalkie.desktop.ui

import java.awt.BasicStroke
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.Area
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import javax.swing.JComponent

/**
 * The channel control as one unit: − and + as its curved ends, and the channel
 * in seven-segment digits between them. Greyed digits mean not connected; the
 * buttons still work.
 */
class ChannelUnit(private val onDown: () -> Unit, private val onUp: () -> Unit) : JComponent() {
    var channel = 1
        set(value) { field = value; repaint() }
    var connected = true
        set(value) { field = value; repaint() }

    private var hover: Int = 0   // -1 over −, 1 over +, 0 elsewhere

    init {
        preferredSize = Dimension(420, 96)
        maximumSize = Dimension(Int.MAX_VALUE, 96)
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        val mouse = object : MouseAdapter() {
            override fun mouseClicked(event: MouseEvent) {
                when (side(event.x)) {
                    -1 -> onDown()
                    1 -> onUp()
                }
            }

            override fun mouseMoved(event: MouseEvent) {
                val now = side(event.x)
                if (now != hover) { hover = now; repaint() }
            }

            override fun mouseExited(event: MouseEvent) {
                hover = 0
                repaint()
            }
        }
        addMouseListener(mouse)
        addMouseMotionListener(mouse)
    }

    private fun side(x: Int) = when {
        x < END -> -1
        x > width - END -> 1
        else -> 0
    }

    override fun paintComponent(graphics: Graphics) {
        val g = graphics.create() as Graphics2D
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        val w = width.toDouble()
        val h = height.toDouble()
        val arc = h * 0.6

        // The ends: one rounded bar with the middle cut away, so only the outer corners curve.
        val ends = Area(RoundRectangle2D.Double(0.0, 0.0, w, h, arc, arc))
        val left = Area(ends).apply { intersect(Area(Rectangle2D.Double(0.0, 0.0, END.toDouble(), h))) }
        val right = Area(ends).apply { intersect(Area(Rectangle2D.Double(w - END, 0.0, END.toDouble(), h))) }
        g.color = if (hover == -1) Look.CONTROL_HOVER else Look.CONTROL
        g.fill(left)
        g.color = if (hover == 1) Look.CONTROL_HOVER else Look.CONTROL
        g.fill(right)

        // The display between them.
        g.color = Look.DISPLAY
        g.fill(Rectangle2D.Double(END.toDouble(), 0.0, w - 2 * END, h))
        g.color = Look.CONTROL
        g.stroke = BasicStroke(2f)
        g.draw(Rectangle2D.Double(END + 1.0, 1.0, w - 2 * END - 2, h - 2))

        g.color = Look.CONTROL_TEXT
        g.font = font.deriveFont(Font.BOLD, 34f)
        centered(g, "−", END / 2.0, h / 2)
        centered(g, "+", w - END / 2.0, h / 2)

        // Unlit segments behind the number, like a real display. DSEG draws "!" as an unlit digit.
        g.font = Look.SEVEN_SEGMENT.deriveFont(56f)
        g.color = Look.GHOST
        centered(g, "88", w / 2, h / 2)
        g.color = if (connected) Look.DIGITS else Look.DIGITS_OFF
        centered(g, if (channel < 10) "!$channel" else "$channel", w / 2, h / 2)
        g.dispose()
    }

    private fun centered(g: Graphics2D, text: String, x: Double, y: Double) {
        val metrics = g.fontMetrics
        g.drawString(text, (x - metrics.stringWidth(text) / 2.0).toFloat(), (y + (metrics.ascent - metrics.descent) / 2.0).toFloat())
    }

    private companion object {
        const val END = 84
    }
}
