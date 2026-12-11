package wifiwalkie.desktop.ui

import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.BorderFactory
import javax.swing.BoxLayout
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.border.TitledBorder
import wifiwalkie.core.PeerInfo

/** Everyone else on the channel, with who's talking or keying Morse and each one's ping. */
class PeerListPanel : JPanel(BorderLayout()) {
    private val rows = JPanel().apply {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        border = BorderFactory.createEmptyBorder(4, 6, 4, 6)
    }
    private val title = BorderFactory.createTitledBorder("On this channel")

    init {
        border = title
        preferredSize = Dimension(220, 0)
        add(JScrollPane(rows).apply { border = null }, BorderLayout.CENTER)
        show(emptyList(), emptySet(), emptySet())
    }

    /** Call on the Swing thread. */
    fun show(peers: List<PeerInfo>, talking: Set<Int>, keying: Set<Int>) {
        rows.removeAll()
        if (peers.isEmpty()) rows.add(JLabel("<html><i>Nobody yet…</i></html>"))
        for (peer in peers.sortedBy { it.name.lowercase() }) {
            val dot = when (peer.id) {
                in talking -> "<font color='#2E7D32'>● TALKING</font>"
                in keying -> "<font color='#1565C0'>● MORSE</font>"
                else -> "<font color='#9E9E9E'>○</font>"
            }
            val ping = peer.pingMs?.let { "<font color='#757575'>$it ms</font>" } ?: ""
            rows.add(JLabel("<html>$dot <b>${escape(peer.name.ifBlank { "…" })}</b> $ping</html>").apply {
                border = BorderFactory.createEmptyBorder(3, 0, 3, 0)
            })
        }
        (border as TitledBorder).title = "On this channel (${peers.size})"
        rows.revalidate()
        repaint()
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
