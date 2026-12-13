package wifiwalkie.desktop

import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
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
import javax.swing.SwingConstants
import javax.swing.SwingUtilities
import javax.swing.WindowConstants
import javax.swing.text.AbstractDocument
import wifiwalkie.core.Channels
import wifiwalkie.core.JoinCode
import wifiwalkie.core.Names
import wifiwalkie.core.Walkie
import wifiwalkie.core.WalkieState
import wifiwalkie.desktop.ui.ChannelUnit
import wifiwalkie.desktop.ui.Look
import wifiwalkie.desktop.ui.MorseGuide
import wifiwalkie.desktop.ui.PeerCard

/**
 * The desktop window, in the phone's four sections: the title bar and identity
 * strip across the top, then the channel unit and push-to-talk, with the Morse
 * chart on the left and the peers on the right. It only draws [WalkieState] and
 * passes presses to [walkie].
 */
class WalkieWindow(private val walkie: Walkie) {
    private val frame = JFrame("Wi-Fi Walkie")
    private var state = walkie.state

    private val callsign = JLabel().apply {
        font = font.deriveFont(Font.BOLD, 16f)
        foreground = Color.WHITE
        border = BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(Look.STRIP_TEXT, 1, true),
            BorderFactory.createEmptyBorder(4, 10, 4, 10),
        )
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        toolTipText = "Change your callsign"
        addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(event: MouseEvent) = rename()
        })
    }
    private val network = JLabel().apply { foreground = Look.STRIP_TEXT }
    private val joinButton = control("") { showJoinCode() }
    private val channelUnit = ChannelUnit(
        onDown = { walkie.setChannel((state.channel + Channels.COUNT - 2) % Channels.COUNT + 1) },
        onUp = { walkie.setChannel(state.channel % Channels.COUNT + 1) },
    )
    private val pttText = JLabel("", SwingConstants.CENTER).apply {
        font = font.deriveFont(Font.BOLD, 26f)
        foreground = Color.WHITE
    }
    private val morseToggle = JLabel().apply {
        font = font.deriveFont(Font.BOLD, 13f)
        foreground = Color.WHITE
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        isOpaque = false
        addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(event: MouseEvent) = walkie.setMorseMode(!state.morseMode)
        })
    }
    private val ptt = JPanel(BorderLayout())
    private val talkArea = JPanel(CardLayout())
    private val error = JLabel(" ").apply { foreground = Look.ERROR }
    private val peersTitle = JLabel().apply {
        font = font.deriveFont(Font.BOLD, 12f)
        foreground = Look.MUTED
        border = BorderFactory.createEmptyBorder(10, Look.GAP, 6, Look.GAP)
    }
    private val peerList = JPanel().apply {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        background = Look.BACKGROUND
    }

    init {
        frame.defaultCloseOperation = WindowConstants.EXIT_ON_CLOSE
        frame.contentPane.background = Look.BACKGROUND
        val top = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(titleBar())
            add(identityStrip())
        }
        val body = JPanel(BorderLayout()).apply {
            background = Look.BACKGROUND
            add(MorseGuide().apply { background = Look.BACKGROUND }, BorderLayout.WEST)
            add(middle(), BorderLayout.CENTER)
            add(peersColumn(), BorderLayout.EAST)
        }
        frame.add(top, BorderLayout.NORTH)
        frame.add(body, BorderLayout.CENTER)
        frame.size = Dimension(1060, 680)
        frame.minimumSize = Dimension(860, 560)
        frame.setLocationRelativeTo(null)

        KeyHoldInput(frame, KeyEvent.VK_SPACE) { down -> walkie.setPressed(down) }
        walkie.onChange = { next -> SwingUtilities.invokeLater { render(next) } }
        render(state)
    }

    fun show() {
        frame.isVisible = true
    }

    // ---- 1. Title bar ----

    private fun titleBar() = JPanel(BorderLayout()).apply {
        background = Look.TITLE_BAR
        border = BorderFactory.createEmptyBorder(0, Look.GAP, 0, 0)
        preferredSize = Dimension(0, 52)
        maximumSize = Dimension(Int.MAX_VALUE, 52)
        add(JLabel("Wi-Fi Walkie").apply {
            font = font.deriveFont(Font.BOLD, 20f)
            foreground = Color.WHITE
        }, BorderLayout.CENTER)
        add(JLabel("⚙", SwingConstants.CENTER).apply {
            font = font.deriveFont(22f)
            foreground = Color.WHITE
            preferredSize = Dimension(56, 52)
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            toolTipText = "Settings"
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(event: MouseEvent) = showSettings()
            })
        }, BorderLayout.EAST)
    }

    // ---- 2. Identity strip ----

    /** Callsign with the network under it, and Join Code beside both (or beside the callsign alone). */
    private fun identityStrip() = JPanel(BorderLayout(Look.GAP, 0)).apply {
        background = Look.STRIP
        border = BorderFactory.createEmptyBorder(10, Look.GAP, 10, Look.GAP)
        maximumSize = Dimension(Int.MAX_VALUE, 80)
        val callsignRow = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            isOpaque = false
            add(JLabel("Callsign").apply {
                foreground = Look.STRIP_TEXT
                font = font.deriveFont(14f)
            })
            add(Box.createHorizontalStrut(10))
            add(callsign)
            alignmentX = Component.LEFT_ALIGNMENT
        }
        network.alignmentX = Component.LEFT_ALIGNMENT
        network.border = BorderFactory.createEmptyBorder(6, 0, 0, 0)
        val names = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(callsignRow)
            add(network)
        }
        add(names, BorderLayout.CENTER)
        add(joinButton, BorderLayout.EAST)
    }

    // ---- 3 and 4. Channel unit and talk area ----

    private fun middle(): JComponent {
        val corner = JPanel(FlowLayout(FlowLayout.LEFT, Look.GAP, Look.GAP)).apply {
            isOpaque = false
            add(morseToggle)
        }
        ptt.add(corner, BorderLayout.NORTH)
        ptt.add(pttText, BorderLayout.CENTER)
        ptt.add(JLabel("or hold Space", SwingConstants.CENTER).apply {
            foreground = Color(255, 255, 255, 190)
            border = BorderFactory.createEmptyBorder(0, 0, 18, 0)
        }, BorderLayout.SOUTH)
        ptt.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        ptt.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(event: MouseEvent) {
                if (SwingUtilities.isLeftMouseButton(event)) walkie.setPressed(true)
            }

            override fun mouseReleased(event: MouseEvent) {
                if (SwingUtilities.isLeftMouseButton(event)) walkie.setPressed(false)
            }
        })
        val connect = control("Connect") { walkie.connect() }
        talkArea.add(ptt, PTT)
        talkArea.add(JPanel(FlowLayout(FlowLayout.CENTER, 0, 24)).apply {
            background = Look.BACKGROUND
            add(connect)
        }, CONNECT)

        val unit = JPanel(BorderLayout()).apply {
            background = Look.BACKGROUND
            border = BorderFactory.createEmptyBorder(Look.GAP, Look.GAP, Look.GAP, Look.GAP)
            add(channelUnit, BorderLayout.CENTER)
        }
        error.border = BorderFactory.createEmptyBorder(4, Look.GAP, 4, Look.GAP)
        return JPanel(BorderLayout()).apply {
            background = Look.BACKGROUND
            add(unit, BorderLayout.NORTH)
            add(talkArea, BorderLayout.CENTER)
            add(error, BorderLayout.SOUTH)
        }
    }

    private fun peersColumn(): JComponent = JPanel(BorderLayout()).apply {
        background = Look.BACKGROUND
        border = BorderFactory.createMatteBorder(0, 1, 0, 0, Look.LINE)
        preferredSize = Dimension(340, 0)
        add(peersTitle, BorderLayout.NORTH)
        add(JScrollPane(peerList).apply {
            border = null
            viewport.background = Look.BACKGROUND
        }, BorderLayout.CENTER)
    }

    /** A button in the shared style: the control color, the small corner, bold text. */
    private fun control(text: String, onClick: () -> Unit) = JButton(text).apply {
        isFocusable = false
        background = Look.CONTROL
        foreground = Look.CONTROL_TEXT
        font = font.deriveFont(Font.BOLD, 14f)
        putClientProperty("JButton.arc", Look.CORNER)
        border = BorderFactory.createEmptyBorder(8, 14, 8, 14)
        addActionListener { onClick() }
    }

    // ---- Drawing ----

    private fun render(next: WalkieState) {
        state = next
        callsign.text = next.name
        network.text = next.networkName?.let { "Network  $it" } ?: ""
        network.isVisible = next.networkName != null
        joinButton.text = if (next.networkName != null) "<html><center>Join<br>Code</center></html>" else "Join Code"
        channelUnit.channel = next.channel
        channelUnit.connected = next.connected

        (talkArea.layout as CardLayout).show(talkArea, if (next.connected) PTT else CONNECT)
        morseToggle.text = if (next.morseMode) "MORSE ✓" else "MORSE"
        // Solid colors only: see-through ones smear when Swing repaints.
        morseToggle.isOpaque = next.morseMode
        morseToggle.background = Color(0x0D, 0x3C, 0x78)
        morseToggle.border = BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(Color.WHITE, 1, true),
            BorderFactory.createEmptyBorder(6, 10, 6, 10),
        )
        ptt.background = when {
            next.morseMode && next.pressing -> Look.SENDING
            next.morseMode -> Look.MORSE
            next.pressing -> Look.TALKING
            next.talkBlocked -> Look.BLOCKED
            else -> Look.TALK
        }
        pttText.text = when {
            next.morseMode && next.pressing -> "SENDING…"
            next.morseMode -> "HOLD FOR MORSE"
            next.pressing -> "TALKING…"
            next.talkBlocked -> "WAIT, SOMEONE'S TALKING"
            else -> "HOLD TO TALK"
        }
        error.text = next.error ?: " "

        peersTitle.text = if (next.connected) "ON THIS CHANNEL  ${next.peers.size}" else "NOT CONNECTED"
        peerList.removeAll()
        for (peer in next.peers) {
            peerList.add(PeerCard(peer, onOpenHistory = { showHistory(peer.id, peer.name) }, onToggleMute = { walkie.toggleMute(peer.id) }))
        }
        if (next.suggestJoinCode) {
            peerList.add(JLabel("<html><div style='width:230px'>Nobody here yet. If others are on this channel but don't show up, " +
                "the network may be blocking automatic discovery. Use <b>Join Code</b> to connect directly.</div></html>").apply {
                border = BorderFactory.createEmptyBorder(10, Look.GAP, 10, Look.GAP)
                foreground = Look.MUTED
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
        // Plain text, not a box. Clicking it highlights the whole code and copies it.
        val code = state.joinCode
        val copied = JLabel(if (code != null) "Click to copy" else " ").apply { foreground = Look.MUTED }
        val mine = JTextField(code ?: "none (no network address)").apply {
            isEditable = false
            border = null
            isOpaque = false
            putClientProperty("JComponent.focusWidth", 0)
            font = Font(Font.MONOSPACED, Font.BOLD, 26)
            if (code != null) {
                cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                addMouseListener(object : MouseAdapter() {
                    override fun mouseReleased(event: MouseEvent) {
                        requestFocusInWindow()
                        selectAll()
                        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(code), null)
                        copied.text = "Copied"
                    }
                })
            }
        }
        val theirs = JTextField(14).apply {
            font = Font(Font.MONOSPACED, Font.PLAIN, 18)
            putClientProperty("JTextField.placeholderText", "9 letters")
        }
        val message = JLabel(" ").apply { foreground = Look.ERROR }
        val complete = { JoinCode.lettersOf(theirs.text).length == JoinCode.LETTERS }
        val submit = {
            if (complete()) {
                when (walkie.join(theirs.text)) {
                    is JoinCode.Result.Valid -> dialog.dispose()
                    JoinCode.Result.Typo -> message.text = "That code has a typo. Check each letter."
                    JoinCode.Result.Invalid -> message.text = "That isn't a join code."
                }
            }
        }
        val join = control("Join") { submit() }.apply { isEnabled = false }
        (theirs.document as AbstractDocument).documentFilter = JoinCodeTyping(theirs) {
            join.isEnabled = complete()
            message.text = " "
        }
        theirs.addActionListener { submit() }
        val content = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = BorderFactory.createEmptyBorder(14, 16, 14, 16)
            add(JLabel("Your join code for channel ${state.channel}:"))
            add(mine)
            add(copied)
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
        val connection = control(if (state.connected) "Disconnect" else "Connect") {
            if (state.connected) walkie.disconnect() else walkie.connect()
            dialog.dispose()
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
        if (history.isEmpty()) return
        val text = JTextArea(history.joinToString("\n"), 10, 32).apply {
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
