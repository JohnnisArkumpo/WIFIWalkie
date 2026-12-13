package wifiwalkie.core.morse

/**
 * Morse from everyone on the channel, decoded separately for each sender.
 *
 * Each sender has a current message, shown on their card. When they start
 * keying again after [resetAfterMs] of quiet, the current message moves into
 * their history and a fresh one begins. Muting a sender only silences their
 * beep in [beepVolume]; their letters are still decoded.
 *
 * Call [setSignal] on every change of a peer's signal, and [tick] often (every
 * few tens of milliseconds) so letter and word gaps are noticed. Safe from any thread.
 */
class GroupMorse(
    private val unitMs: Long = MorseDecoder.DEFAULT_UNIT_MS,
    private val resetAfterMs: Long = RESET_AFTER_MS,
) {
    private class Sender(val decoder: MorseDecoder) {
        var on = false
        var lastChangeMs: Long? = null
        val current = StringBuilder()
        val history = ArrayList<String>()
    }

    private val senders = HashMap<Int, Sender>()
    private val muted = HashSet<Int>()

    /** Returns true if what's shown for [peerId] changed. */
    @Synchronized
    fun setSignal(peerId: Int, on: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean {
        val sender = senders.getOrPut(peerId) { Sender(MorseDecoder(unitMs)) }
        if (on == sender.on) return false
        // Anything still pending from before this press belongs to the old message.
        var changed = append(sender, sender.decoder.update(on, nowMs))
        val last = sender.lastChangeMs
        if (on && last != null && nowMs - last >= resetAfterMs && sender.current.isNotBlank()) {
            sender.history.add(sender.current.toString().trim())
            sender.current.clear()
            changed = true
        }
        sender.on = on
        sender.lastChangeMs = nowMs
        return changed
    }

    /** Notices letter and word gaps. Returns true if anything shown changed. */
    @Synchronized
    fun tick(nowMs: Long = System.currentTimeMillis()): Boolean {
        var changed = false
        for (sender in senders.values) changed = append(sender, sender.decoder.update(sender.on, nowMs)) || changed
        return changed
    }

    /** Forgets peers who left. */
    @Synchronized
    fun retainPeers(peerIds: Set<Int>) {
        senders.keys.retainAll(peerIds)
        muted.retainAll(peerIds)
    }

    /** The current message from [peerId], or "" if there's none. */
    @Synchronized
    fun text(peerId: Int): String = senders[peerId]?.current?.toString()?.trimEnd() ?: ""

    /** Everything [peerId] has sent since they joined, oldest first, including the current message. */
    @Synchronized
    fun history(peerId: Int): List<String> {
        val sender = senders[peerId] ?: return emptyList()
        val current = sender.current.toString().trim()
        return if (current.isEmpty()) sender.history.toList() else sender.history + current
    }

    @Synchronized
    fun isKeying(peerId: Int): Boolean = senders[peerId]?.on == true

    @Synchronized
    fun isMuted(peerId: Int): Boolean = peerId in muted

    @Synchronized
    fun setMuted(peerId: Int, mute: Boolean) {
        if (mute) muted.add(peerId) else muted.remove(peerId)
    }

    /**
     * How loud other people's Morse beep should be: the share of unmuted peers in
     * [peerIds] keying right now, from 0 (nobody) to 1 (all of them).
     */
    @Synchronized
    fun beepVolume(peerIds: Collection<Int>): Double {
        val unmuted = peerIds.filter { it !in muted }
        if (unmuted.isEmpty()) return 0.0
        return unmuted.count { senders[it]?.on == true }.toDouble() / unmuted.size
    }

    // Call while holding `this`.
    private fun append(sender: Sender, text: String): Boolean {
        // A message never starts with a word gap.
        val added = if (sender.current.isEmpty()) text.trimStart() else text
        if (added.isEmpty()) return false
        sender.current.append(added)
        return true
    }

    companion object {
        /** Quiet for this long, then keying again, starts a fresh message. */
        const val RESET_AFTER_MS = 10_000L
    }
}
