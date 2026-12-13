package wifiwalkie.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import wifiwalkie.core.morse.GroupMorse

class GroupMorseTest {
    private val unit = 100L
    private val morse = GroupMorse(unitMs = unit, resetAfterMs = 2000)
    private var clock = 1_000_000L

    /** Peer [id] keys [pattern] ('.' and '-') starting now. */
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
    fun `each sender is decoded separately`() {
        key(1, "..."); gap(3)
        key(2, ".-"); gap(3)
        key(1, "---"); gap(3)
        assertEquals("S O", morse.text(1))   // a word gap passed while Bob keyed
        assertEquals("A", morse.text(2))
        assertEquals("", morse.text(3))
    }

    @Test
    fun `two senders keying at once are decoded separately`() {
        // Alice holds a dash while Bob taps a dot inside it.
        morse.setSignal(1, true, clock)
        morse.setSignal(2, true, clock + 50)
        morse.setSignal(2, false, clock + 150)
        morse.setSignal(1, false, clock + 300)
        clock += 300
        gap(4)
        assertEquals("T", morse.text(1))
        assertEquals("E", morse.text(2))
    }

    @Test
    fun `word gaps add a space but never start a message`() {
        key(1, "."); gap(10)
        key(1, "-"); gap(3)
        assertEquals("E T", morse.text(1))
    }

    @Test
    fun `keying after a long pause starts a fresh message and keeps the old one in history`() {
        key(1, "..."); gap(3)
        key(1, "---"); gap(3)
        clock += 2000
        key(1, "..."); gap(3)
        assertEquals("S", morse.text(1))
        assertEquals(listOf("SO", "S"), morse.history(1))
    }

    @Test
    fun `a short pause keeps the message going`() {
        key(1, "..."); gap(3)
        clock += 1500
        key(1, "---"); gap(3)
        assertEquals("S O", morse.text(1))
        assertEquals(listOf("S O"), morse.history(1))
    }

    @Test
    fun `beep volume is the share of unmuted peers keying`() {
        val everyone = listOf(1, 2, 3, 4)
        assertEquals(0.0, morse.beepVolume(emptyList()))
        morse.setSignal(1, true, clock)
        assertEquals(0.25, morse.beepVolume(everyone))
        morse.setSignal(2, true, clock)
        assertEquals(0.5, morse.beepVolume(everyone))
        // Muting someone takes them out of both counts.
        morse.setMuted(4, true)
        assertEquals(2.0 / 3, morse.beepVolume(everyone))
        morse.setMuted(1, true)
        assertEquals(0.5, morse.beepVolume(everyone))
        assertTrue(morse.isMuted(1))
    }

    @Test
    fun `muting only silences the beep`() {
        morse.setMuted(1, true)
        key(1, "."); gap(3)
        assertEquals("E", morse.text(1))
        morse.setSignal(1, true, clock)
        assertTrue(morse.isKeying(1))
        assertEquals(0.0, morse.beepVolume(listOf(1)))
    }

    @Test
    fun `peers who leave are forgotten`() {
        key(1, "."); gap(3)
        morse.setMuted(1, true)
        morse.retainPeers(emptySet())
        assertEquals("", morse.text(1))
        assertFalse(morse.isMuted(1))
    }
}
