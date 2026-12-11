package wifiwalkie.core

import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import wifiwalkie.core.morse.GroupMorse

class GroupMorseTest {
    private val unit = 100L
    private val morse = GroupMorse(unitMs = unit)
    private var clock = 1_000_000L

    private fun peer(id: Int, name: String) = PeerInfo(id, name, InetSocketAddress(0), null)

    /** Peer [id] keys [pattern] ('.' and '-') starting now, then the clock moves past the letter gap. */
    private fun key(id: Int, pattern: String) {
        for (mark in pattern) {
            morse.setSignal(id, true, clock)
            clock += if (mark == '.') unit else unit * 3
            morse.setSignal(id, false, clock)
            clock += unit
        }
    }

    private fun gap(units: Int) {
        repeat(units) {
            clock += unit
            morse.tick(clock)
        }
    }

    @Test
    fun `letters are labeled by sender`() {
        morse.updatePeers(listOf(peer(1, "Alice"), peer(2, "Bob")))
        key(1, "..."); gap(3)
        key(1, "---"); gap(3)
        key(2, ".-"); gap(3)
        key(1, "..."); gap(3)
        assertEquals(listOf("Alice: SO", "Bob: A", "Alice: S"), morse.transcript())
    }

    @Test
    fun `two senders keying at once are decoded separately`() {
        morse.updatePeers(listOf(peer(1, "Alice"), peer(2, "Bob")))
        // Alice holds a dash while Bob taps a dot inside it.
        morse.setSignal(1, true, clock)
        morse.setSignal(2, true, clock + 50)
        morse.setSignal(2, false, clock + 150)
        morse.setSignal(1, false, clock + 300)
        clock += 300
        gap(4)
        assertEquals(setOf("Alice: T", "Bob: E"), morse.transcript().toSet())
    }

    @Test
    fun `word gaps add a space but never start a line`() {
        morse.updatePeers(listOf(peer(1, "Alice")))
        gap(10)
        key(1, "."); gap(10)
        key(1, "-"); gap(3)
        assertEquals(listOf("Alice: E T"), morse.transcript())
    }

    @Test
    fun `lines keep their name after the sender leaves`() {
        morse.updatePeers(listOf(peer(1, "Alice")))
        key(1, "."); gap(3)
        morse.updatePeers(emptyList())
        assertEquals(listOf("Alice: E"), morse.transcript())
    }

    @Test
    fun `buzz strength is the share of peers keying`() {
        assertEquals(0.0, morse.buzzStrength(0))
        morse.setSignal(1, true, clock)
        assertEquals(0.25, morse.buzzStrength(4))
        morse.setSignal(2, true, clock)
        assertEquals(0.5, morse.buzzStrength(4))
        morse.setSignal(1, false, clock)
        assertEquals(1.0, morse.buzzStrength(1))
        morse.updatePeers(emptyList())
        assertEquals(0.0, morse.buzzStrength(4))
    }
}
