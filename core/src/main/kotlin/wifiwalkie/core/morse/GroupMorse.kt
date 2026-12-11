package wifiwalkie.core.morse

import wifiwalkie.core.PeerInfo

/**
 * Morse from everyone on the channel: each sender gets their own [MorseDecoder],
 * and the decoded letters go into one transcript labeled by sender, such as
 * "Alice: SOS". Consecutive letters from the same sender share a line.
 *
 * Call [setSignal] on every change of a peer's signal, and [tick] often (every
 * few tens of milliseconds) so letter and word gaps are noticed. Safe from any thread.
 */
class GroupMorse(private val unitMs: Long = MorseDecoder.DEFAULT_UNIT_MS, private val maxLines: Int = 200) {

    private class Sender(val decoder: MorseDecoder) {
        var on = false
    }

    private class Line(val peerId: Int, val text: StringBuilder)

    private val senders = LinkedHashMap<Int, Sender>()
    private val names = HashMap<Int, String>()   // kept after a peer leaves, so old lines keep their label
    private val lines = ArrayList<Line>()

    /** How many peers are holding their key down right now. */
    @get:Synchronized
    val keyingCount: Int
        get() = senders.values.count { it.on }

    /** Returns true if the transcript changed. */
    @Synchronized
    fun setSignal(peerId: Int, on: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        val sender = senders.getOrPut(peerId) { Sender(MorseDecoder(unitMs)) }
        sender.on = on
        return add(peerId, sender.decoder.update(on, nowMs))
    }

    /** Notices letter and word gaps. Returns true if the transcript changed. */
    @Synchronized
    fun tick(nowMs: Long = System.currentTimeMillis()): Boolean {
        var changed = false
        for ((id, sender) in senders) changed = add(id, sender.decoder.update(sender.on, nowMs)) || changed
        return changed
    }

    /** Keeps names current, and forgets the decoders of peers who left. */
    @Synchronized
    fun updatePeers(peers: List<PeerInfo>) {
        for (peer in peers) names[peer.id] = peer.name
        val present = peers.map { it.id }.toSet()
        senders.keys.retainAll(present)
    }

    /** The transcript, one line per run of letters from one sender. */
    @Synchronized
    fun transcript(): List<String> = lines.map { "${label(it.peerId)}: ${it.text.trimEnd()}" }

    /**
     * How strongly a phone should buzz: the share of [connectedPeers] keying right
     * now, from 0 (nobody) to 1 (everyone).
     */
    fun buzzStrength(connectedPeers: Int): Double =
        if (connectedPeers <= 0) 0.0 else (keyingCount.toDouble() / connectedPeers).coerceIn(0.0, 1.0)

    // Call while holding `this`.
    private fun add(peerId: Int, text: String): Boolean {
        if (text.isEmpty()) return false
        val last = lines.lastOrNull()
        if (last != null && last.peerId == peerId) {
            last.text.append(text)
            return true
        }
        // A new line never starts with a word gap.
        val trimmed = text.trimStart()
        if (trimmed.isEmpty()) return false
        lines.add(Line(peerId, StringBuilder(trimmed)))
        if (lines.size > maxLines) lines.removeAt(0)
        return true
    }

    private fun label(peerId: Int) = names[peerId]?.ifBlank { null } ?: "Someone"
}
