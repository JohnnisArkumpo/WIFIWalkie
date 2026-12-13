package wifiwalkie.desktop

import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.GridLayout
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JCheckBox
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTextArea
import javax.swing.JTextField
import javax.swing.JToggleButton
import javax.swing.SwingConstants
import javax.swing.SwingUtilities
import javax.swing.WindowConstants
import wifiwalkie.core.Channels
import wifiwalkie.core.JoinCode
import wifiwalkie.core.Names
import wifiwalkie.core.Walkie
import wifiwalkie.core.WalkieState
import wifiwalkie.desktop.ui.MorseGuide
import wifiwalkie.desktop.ui.PeerCard

/**
 * The desktop window: the same screen as the phone in the middle, with the
 * Morse chart on the left and the peers on the right. It only draws
 * [WalkieState] and passes presses to [walkie].
 */
class WalkieWindow(private val walkie: Walkie) {
    private val frame = JFrame("Wi-Fi Walkie")
    private var state = walkie.state

    private val callsign = JButton().apply {
        font = font.deriveFont(Font.BOLD, 16f)
        toolTipText = "Change your callsign"
        addActionListener { rename() }
    }
    private val network = JLabel().apply { foreground = Color.GRAY }
    private val joinButton = JButton().apply {
        isFocusable = false
        addActionListener { showJoinCode() }
    }
    private val channelNumber = JLabel("", SwingConstants.CENTER).apply { font = font.deriveFont(Font.BOLD, 72f) }
    private val pttText = JLabel("", SwingConstants.CENTER).apply {
        font = font.deriveFont(Font.BOLD, 26f)
        foreground = Color.WHITE
    }
    private val pttHint = JLabel("or hold Space", SwingConstants.CENTER).apply { foreground = Color(255, 255, 255, 200) }
    private val morseToggle = JToggleButton("Morse").apply {
        isFocusable = false
        toolTipText = "Switch the button between talking and Morse"
        addActionListener { walkie.setMorseMode(isSelected) }
    }
    private val ptt = JPanel(BorderLayout())
    private val pttArea = JPanel(CardLayout())
    private val error = JLabel(" ").apply { foreground = Color(0xEF, 0x53, 0x50) }
    private val peersTitle = JLabel()
    private val peerList = JPanel().apply { layout = BoxLayout(this, BoxLayout.Y_AXIS) }

    init {
        frame.defaultCloseOperation = WindowConstants.EXIT_ON_CLOSE
        frame.add(MorseGuide(), BorderLayout.WEST)
        frame.add(mainColumn(), BorderLayout.CENTER)
        frame.add(peersColumn(), BorderLayout.EAST)
        frame.size = Dimension(1040, 640)
        frame.minimumSize = Dimension(820, 520)
        frame.setLocationRelativeTo(null)

        KeyHoldInput(frame, KeyEvent.VK_SPACE) { down -> walkie.setPressed(down) }
        walkie.onChange = { next -> SwingUtilities.invokeLater { render(next) } }
        render(state)
    }

    fun show() {
        frame.isVisible = true
    }

    // ---- Layout ----

    private fun mainColumn(): JComponent {
        val title = JLabel("Wi-Fi Walkie", SwingConstants.CENTER).apply { font = font.deriveFont(Font.BOLD, 22f) }
        // Callsign with the network under it, and Join Code beside both (or beside the callsign alone).
        val callsignRow = JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply {
            add(JLabel("Callsign:").apply { font = font.deriveFont(16f) })
            add(callsign)
            alignmentX = Component.LEFT_ALIGNMENT
        }
        network.alignmentX = Component.LEFT_ALIGNMENT
        network.border = BorderFactory.createEmptyBorder(2, 8, 0, 0)
        val names = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(callsignRow)
            add(network)
        }
        val header = JPanel(BorderLayout(12, 0)).apply {
            add(names, BorderLayout.CENTER)
            add(joinButton, BorderLayout.EAST)
            maximumSize = Dimension(440, 70)
        }

        val settingsButton = JButton("⚙").apply {
            font = font.deriveFont(24f)
            isFocusable = false
            toolTipText = "Settings"
            addActionListener { showSettings() }
        }
        val up = JButton("+").apply { font = font.deriveFont(Font.BOLD, 20f); isFocusable = false }
        val down = JButton("−").apply { font = font.deriveFont(Font.BOLD, 20f); isFocusable = false }
        up.addActionListener { walkie.setChannel(state.channel % Channels.COUNT + 1) }
        down.addActionListener { walkie.setChannel((state.channel + Channels.COUNT - 2) % Channels.COUNT + 1) }
        val tuner = JPanel(BorderLayout(16, 0)).apply {
            add(settingsButton, BorderLayout.WEST)
            add(channelNumber, BorderLayout.CENTER)
            add(JPanel(GridLayout(2, 1, 0, 6)).apply { add(up); add(down) }, BorderLayout.EAST)
            maximumSize = Dimension(420, 110)
            border = BorderFactory.createEmptyBorder(8, 0, 8, 0)
        }

        // The push-to-talk button, with the Talk/Morse switch in its top-left corner.
        val corner = JPanel(FlowLayout(FlowLayout.LEFT, 8, 8)).apply {
            isOpaque = false
            add(morseToggle)
        }
        val labels = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(pttText, BorderLayout.CENTER)
            add(pttHint, BorderLayout.SOUTH)
            border = BorderFactory.createEmptyBorder(0, 0, 40, 0)
        }
        ptt.add(corner, BorderLayout.NORTH)
        ptt.add(labels, BorderLayout.CENTER)
        ptt.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        ptt.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(event: MouseEvent) {
                if (SwingUtilities.isLeftMouseButton(event)) walkie.setPressed(true)
            }

            override fun mouseReleased(event: MouseEvent) {
                if (SwingUtilities.isLeftMouseButton(event)) walkie.setPressed(false)
            }
        })
        val connect = JButton("Connect").apply {
            font = font.deriveFont(Font.BOLD, 16f)
            isFocusable = false
            addActionListener { walkie.connect() }
        }
        pttArea.add(ptt, PTT)
        pttArea.add(JPanel(FlowLayout(FlowLayout.CENTER, 0, 24)).apply { add(connect) }, CONNECT)

        val top = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            for (part in listOf(title, header, tuner)) {
                (part as JComponent).alignmentX = Component.CENTER_ALIGNMENT
                add(part)
                add(Box.createVerticalStrut(8))
            }
        }
        return JPanel(BorderLayout(0, 8)).apply {
            border = BorderFactory.createEmptyBorder(12, 16, 12, 16)
            add(top, BorderLayout.NORTH)
            add(pttArea, BorderLayout.CENTER)
            add(error, BorderLayout.SOUTH)
        }
    }

    private fun peersColumn(): JComponent = JPanel(BorderLayout(0, 6)).apply {
        border = BorderFactory.createEmptyBorder(12, 0, 12, 12)
        preferredSize = Dimension(330, 0)
        peersTitle.font = peersTitle.font.deriveFont(Font.BOLD, 14f)
        add(peersTitle, BorderLayout.NORTH)
        add(JScrollPane(peerList).apply { border = BorderFactory.createLineBorder(Color(0x44, 0x44, 0x44)) }, BorderLayout.CENTER)
    }

    // ---- Drawing ----

    private fun render(next: WalkieState) {
        state = next
        callsign.text = next.name
        network.text = next.networkName?.let { "Network: $it" } ?: ""
        network.isVisible = next.networkName != null
        joinButton.text = if (next.networkName != null) "<html><center>Join<br>Code</center></html>" else "Join Code"
        network.toolTipText = next.networkName
        channelNumber.text = "${next.channel}"
        channelNumber.foreground = if (next.connected) Color(0xEE, 0xEE, 0xEE) else Color(0x5A, 0x5A, 0x5A)
        channelNumber.toolTipText = if (next.connected) null else "Not connected"

        (pttArea.layout as CardLayout).show(pttArea, if (next.connected) PTT else CONNECT)
        morseToggle.isSelected = next.morseMode
        ptt.background = when {
            next.morseMode && next.pressing -> Color(0xE0, 0x94, 0x3A)
            next.morseMode -> Color(0x3F, 0x89, 0xCA)
            next.pressing -> Color(0x2E, 0x7D, 0x32)
            next.talkBlocked -> Color(0x75, 0x75, 0x75)
            else -> Color(0x43, 0xA0, 0x47)
        }
        pttText.text = when {
            next.morseMode && next.pressing -> "SENDING…"
            next.morseMode -> "HOLD FOR MORSE"
            next.pressing -> "TALKING…"
            next.talkBlocked -> "WAIT, SOMEONE'S TALKING"
            else -> "HOLD TO TALK"
        }
        error.text = next.error ?: " "

        peersTitle.text = if (next.connected) "On this channel (${next.peers.size})" else "Not connected"
        peerList.removeAll()
        for (peer in next.peers) {
            peerList.add(PeerCard(peer, onOpen = { showHistory(peer.id, peer.name) }, onToggleMute = { walkie.toggleMute(peer.id) }))
        }
        if (next.suggestJoinCode) {
            peerList.add(JLabel("<html><div style='width:240px'>Nobody here yet. If others are on this channel but don't show up, " +
                "the network may be blocking automatic discovery: use <b>Join Code</b> to connect directly.</div></html>").apply {
                border = BorderFactory.createEmptyBorder(10, 10, 10, 10)
                foreground = Color.GRAY
                alignmentX = Component.LEFT_ALIGNMENT
            })
        }
        peerList.revalidate()
        peerList.repaint()
    }

    // ---- Dialogs ----

    private fun rename() {
        val field = JTextField(state.name, 20)
        val choice = JOptionPane.showOptionDialog(
            frame, arrayOf("Callsign (up to ${Names.MAX_LENGTH} characters):", field), "Change callsign",
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, null, arrayOf("Save", "Cancel"), "Save",
        )
        if (choice == 0 && Names.clean(field.text).isNotEmpty()) walkie.rename(field.text)
    }

    private fun showJoinCode() {
        val dialog = JDialog(frame, "Join Code", true)
        val mine = JTextField(state.joinCode ?: "none (no network address)").apply {
            isEditable = false
            font = Font(Font.MONOSPACED, Font.BOLD, 22)
            horizontalAlignment = JTextField.CENTER
        }
        val theirs = JTextField(14).apply { font = Font(Font.MONOSPACED, Font.PLAIN, 18) }
        val message = JLabel(" ").apply { foreground = Color(0xEF, 0x53, 0x50) }
        val join = JButton("Join")
        val submit = {
            when (walkie.join(theirs.text)) {
                is JoinCode.Result.Valid -> dialog.dispose()
                JoinCode.Result.Typo -> message.text = "That code has a typo. Check each letter."
                JoinCode.Result.Invalid -> message.text = "That isn't a join code (like KQM-TRB-XAZ)."
            }
        }
        join.addActionListener { submit() }
        theirs.addActionListener { submit() }
        val content = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = BorderFactory.createEmptyBorder(14, 16, 14, 16)
            add(JLabel("Your join code for channel ${state.channel}:"))
            add(mine)
            add(Box.createVerticalStrut(14))
            add(JLabel("Have someone else's code? Enter it to join them:"))
            add(JPanel(FlowLayout(FlowLayout.LEFT, 0, 4)).apply { add(theirs); add(Box.createHorizontalStrut(8)); add(join) })
            add(message)
            for (part in components) (part as JComponent).alignmentX = Component.LEFT_ALIGNMENT
        }
        dialog.contentPane = content
        dialog.pack()
        dialog.setLocationRelativeTo(frame)
        dialog.isVisible = true
    }

    private fun showSettings() {
        val dialog = JDialog(frame, "Settings", true)
        val oneTalker = JCheckBox("One talker at a time (hear only whoever started first)", state.oneTalkerAtATime).apply {
            addActionListener { walkie.setOneTalkerAtATime(isSelected) }
        }
        val connection = JButton(if (state.connected) "Disconnect" else "Connect").apply {
            addActionListener {
                if (state.connected) walkie.disconnect() else walkie.connect()
                dialog.dispose()
            }
        }
        dialog.contentPane = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = BorderFactory.createEmptyBorder(14, 16, 14, 16)
            add(oneTalker)
            add(Box.createVerticalStrut(12))
            add(connection)
            for (part in components) (part as JComponent).alignmentX = Component.LEFT_ALIGNMENT
        }
        dialog.pack()
        dialog.setLocationRelativeTo(frame)
        dialog.isVisible = true
    }

    private fun showHistory(peerId: Int, name: String) {
        val history = walkie.morseHistory(peerId)
        val text = JTextArea(if (history.isEmpty()) "Nothing yet." else history.joinToString("\n"), 10, 32).apply {
            isEditable = false
            lineWrap = true
            font = Font(Font.MONOSPACED, Font.PLAIN, 15)
        }
        JOptionPane.showMessageDialog(frame, JScrollPane(text), "Morse from $name", JOptionPane.PLAIN_MESSAGE)
    }

    private companion object {
        const val PTT = "ptt"
        const val CONNECT = "connect"
    }
}
