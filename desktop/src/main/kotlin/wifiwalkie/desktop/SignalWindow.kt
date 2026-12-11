package wifiwalkie.desktop

import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.GridLayout
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.BorderFactory
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.WindowConstants
import wifiwalkie.core.PeerInfo
import wifiwalkie.core.Session
import wifiwalkie.core.morse.GroupMorse
import wifiwalkie.core.morse.MorseDecoder
import wifiwalkie.desktop.ui.MorseGuide
import wifiwalkie.desktop.ui.MorseSignalButton
import wifiwalkie.desktop.ui.PeerListPanel
import wifiwalkie.desktop.ui.PressDurationGauge
import wifiwalkie.desktop.ui.TranscriptPanel

/**
 * The call window: who's on the channel, your Morse key, everyone's Morse, and
 * a status line that turns green while someone's voice is playing.
 */
class SignalWindow(channel: Int, myName: String, joinCode: String?) : Session.Listener {

    /** Called with true when the Morse key (M or the button) goes down in this window, false when it comes up. */
    var onLocalSignal: (Boolean) -> Unit = {}

    /** Called with true when space (push-to-talk) goes down in this window, false when it comes up. */
    var onTalk: (Boolean) -> Unit = {}

    private val frame = JFrame("Wi-fi Walkie: channel $channel")
    private val status = JLabel()
    private val localButton = MorseSignalButton("HOLD TO SEND", "SENDING…")
    private val peerButton = MorseSignalButton("NOBODY SENDING", "MORSE INCOMING…")
    private val keyingNames = JLabel(" ", JLabel.CENTER)
    private val pressGauge = PressDurationGauge()
    private val peerList = PeerListPanel()
    private val sentTranscript = TranscriptPanel("You sent")
    private val receivedTranscript = TranscriptPanel("Received")
    private val sentDecoder = MorseDecoder()
    private val receivedMorse = GroupMorse()

    // Only touched on the Swing thread.
    private var peers = emptyList<PeerInfo>()
    private val talkingPeers = HashSet<Int>()
    private val keyingPeers = HashSet<Int>()
    private var talking = false
    private var micAvailable = true
    private var sending = false
    private var pressedAtNanos: Long? = null
    private var lastPressDurationMs = 0L

    init {
        status.border = BorderFactory.createEmptyBorder(6, 10, 6, 10)
        val header = JLabel(
            "<html><b>Channel $channel</b> &nbsp;·&nbsp; You: <b>${escape(myName)}</b> &nbsp;·&nbsp; " +
                "Your join code: <b>${joinCode ?: "none (no network address)"}</b></html>",
        ).apply { border = BorderFactory.createEmptyBorder(8, 10, 4, 10) }

        val transcripts = JPanel(GridLayout(1, 2, 8, 0)).apply {
            add(sentTranscript)
            add(receivedTranscript)
        }
        val lower = JPanel(BorderLayout(8, 0)).apply {
            add(MorseGuide(), BorderLayout.WEST)
            add(transcripts, BorderLayout.CENTER)
        }
        lower.preferredSize = Dimension(1100, 205)

        val localControls = JPanel(BorderLayout(12, 0)).apply {
            border = BorderFactory.createTitledBorder("Your signal")
            add(localButton, BorderLayout.CENTER)
            add(pressGauge, BorderLayout.EAST)
        }
        val peerControls = JPanel(BorderLayout()).apply {
            border = BorderFactory.createTitledBorder("Incoming signal")
            add(peerButton, BorderLayout.CENTER)
            add(keyingNames, BorderLayout.SOUTH)
        }
        val signalControls = JPanel(GridLayout(1, 2, 10, 0)).apply {
            add(localControls)
            add(peerControls)
            preferredSize = Dimension(860, 235)
        }
        val middle = JPanel(BorderLayout(10, 0)).apply {
            add(signalControls, BorderLayout.CENTER)
            add(peerList, BorderLayout.EAST)
        }

        frame.defaultCloseOperation = WindowConstants.EXIT_ON_CLOSE
        val bottom = JPanel(BorderLayout()).apply {
            add(lower, BorderLayout.CENTER)
            add(status, BorderLayout.SOUTH)
        }
        frame.add(header, BorderLayout.NORTH)
        frame.add(middle, BorderLayout.CENTER)
        frame.add(bottom, BorderLayout.SOUTH)
        frame.pack()
        frame.setLocationRelativeTo(null)

        KeyHoldInput(frame, KeyEvent.VK_M) { down ->
            setLocalSignal(down)
        }
        KeyHoldInput(frame, KeyEvent.VK_SPACE) { down ->
            talking = down && micAvailable
            updateStatus()
            onTalk(down)
        }
        localButton.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(event: MouseEvent) {
                if (event.button == MouseEvent.BUTTON1) setLocalSignal(true)
            }

            override fun mouseReleased(event: MouseEvent) {
                if (event.button == MouseEvent.BUTTON1) setLocalSignal(false)
            }
        })
        Timer(30) {
            val pressStart = pressedAtNanos
            val elapsed = if (sending && pressStart != null) {
                (System.nanoTime() - pressStart) / 1_000_000
            } else lastPressDurationMs
            pressGauge.setElapsed(elapsed)
            sentTranscript.append(sentDecoder.update(sending))
            if (receivedMorse.tick()) showReceived()
        }.start()
        refresh()
    }

    fun show() {
        frame.isVisible = true
    }

    override fun onPeersChanged(peers: List<PeerInfo>) {
        SwingUtilities.invokeLater {
            this.peers = peers
            receivedMorse.updatePeers(peers)
            val present = peers.map { it.id }.toSet()
            talkingPeers.retainAll(present)
            keyingPeers.retainAll(present)
            refresh()
        }
    }

    override fun onPeerSignalChanged(peerId: Int, on: Boolean) {
        SwingUtilities.invokeLater {
            if (on) keyingPeers.add(peerId) else keyingPeers.remove(peerId)
            if (receivedMorse.setSignal(peerId, on)) showReceived()
            refresh()
        }
    }

    /** Shows whether a peer's voice is playing. Call from any thread. */
    fun setPeerTalking(peerId: Int, on: Boolean) {
        SwingUtilities.invokeLater {
            if (on) talkingPeers.add(peerId) else talkingPeers.remove(peerId)
            refresh()
        }
    }

    /** Call once at startup if there's no microphone, so push-to-talk shows as unavailable. */
    fun setMicAvailable(available: Boolean) {
        SwingUtilities.invokeLater {
            micAvailable = available
            refresh()
        }
    }

    private fun setLocalSignal(down: Boolean) {
        if (sending == down) return
        sending = down
        if (down) {
            pressedAtNanos = System.nanoTime()
            lastPressDurationMs = 0
        } else {
            val startedAt = pressedAtNanos
            if (startedAt != null) lastPressDurationMs = (System.nanoTime() - startedAt) / 1_000_000
            pressedAtNanos = null
        }
        localButton.setSignalActive(down)
        sentTranscript.append(sentDecoder.update(down))
        updateStatus()
        onLocalSignal(down)
    }

    private fun showReceived() = receivedTranscript.setText(receivedMorse.transcript().joinToString("\n"))

    private fun refresh() {
        peerList.show(peers, talkingPeers, keyingPeers)
        peerButton.setSignalActive(keyingPeers.isNotEmpty())
        keyingNames.text = namesOf(keyingPeers) ?: " "
        updateStatus()
    }

    private fun updateStatus() {
        val others = when {
            peers.isEmpty() -> "waiting for others on this channel…"
            talkingPeers.isNotEmpty() -> "${namesOf(talkingPeers)} TALKING"
            else -> "${peers.size} here"
        }
        val voice = when {
            !micAvailable -> "no microphone"
            talking -> "TALKING"
            else -> "hold SPACE to talk"
        }
        val morse = if (sending) "SENDING · hold for a dot or dash" else "hold M or the button for Morse"
        status.text = "Channel: $others    |    You: $voice · $morse"
        // A green status line while someone's voice is playing.
        status.isOpaque = talkingPeers.isNotEmpty()
        status.background = PEER_TALKING_COLOR
        status.repaint()
    }

    /** "Alice and Bob", or null if [ids] is empty. */
    private fun namesOf(ids: Set<Int>): String? {
        if (ids.isEmpty()) return null
        val names = peers.filter { it.id in ids }.map { it.name.ifBlank { "Someone" } }.sorted()
        return when (names.size) {
            0 -> "Someone"
            1 -> names[0]
            else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
        }
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private companion object {
        val PEER_TALKING_COLOR = Color(0xA5D6A7)
    }
}
