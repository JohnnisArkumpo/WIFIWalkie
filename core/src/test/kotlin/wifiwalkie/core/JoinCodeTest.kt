package wifiwalkie.core

import java.net.Inet4Address
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JoinCodeTest {
    private fun ip(text: String) = InetAddress.getByName(text) as Inet4Address

    @Test
    fun roundTripsEveryChannel() {
        for (address in listOf("10.48.78.175", "0.0.0.0", "255.255.255.255", "192.168.1.20")) {
            for (channel in Channels.FIRST..Channels.LAST) {
                val code = JoinCode.encode(ip(address), channel)
                assertEquals(JoinCode.Result.Valid(ip(address), channel), JoinCode.decode(code), code)
            }
        }
    }

    @Test
    fun looksLikeThreeGroupsOfThreeLetters() {
        val code = JoinCode.encode(ip("10.48.78.175"), 1)
        assertTrue(Regex("[A-Z]{3}-[A-Z]{3}-[A-Z]{3}").matches(code), code)
    }

    @Test
    fun ignoresCaseSpacesAndDashes() {
        val code = JoinCode.encode(ip("10.48.78.64"), 22)
        val typed = " " + code.replace("-", " ").lowercase() + " "
        assertEquals(JoinCode.Result.Valid(ip("10.48.78.64"), 22), JoinCode.decode(typed))
        assertEquals(JoinCode.decode(code), JoinCode.decode(code.replace("-", "")))
    }

    @Test
    fun typingKeepsOnlyLettersAndAddsTheDashes() {
        assertEquals("", JoinCode.formatTyped(JoinCode.lettersOf("")))
        assertEquals("KQ", JoinCode.formatTyped(JoinCode.lettersOf("kq")))
        assertEquals("KQM", JoinCode.formatTyped(JoinCode.lettersOf("KQM-")))
        assertEquals("KQM-T", JoinCode.formatTyped(JoinCode.lettersOf("kqm t")))
        assertEquals("KQM-TRB-XAZ", JoinCode.formatTyped(JoinCode.lettersOf("kqm-trb-xaz-extra 123")))
        assertEquals("ABCDEFGHI", JoinCode.lettersOf("a1b2c3-d e.f/g h i j"))
        // A pasted code, with or without dashes, decodes the same once formatted.
        val code = JoinCode.encode(ip("10.48.78.64"), 5)
        assertEquals(JoinCode.decode(code), JoinCode.decode(JoinCode.formatTyped(JoinCode.lettersOf(code.replace("-", "").lowercase()))))
    }

    @Test
    fun catchesEverySingleWrongLetter() {
        val code = JoinCode.encode(ip("10.48.79.218"), 7).replace("-", "")
        for (position in code.indices) {
            for (letter in 'A'..'Z') {
                if (letter == code[position]) continue
                val wrong = code.substring(0, position) + letter + code.substring(position + 1)
                assertEquals(JoinCode.Result.Typo, JoinCode.decode(wrong), wrong)
            }
        }
    }

    @Test
    fun rejectsThingsThatArentCodes() {
        for (text in listOf("", "ABC", "ABCDEFGHIJ", "ABC-DEF-GH1", "10.48.78.175", "ÄBC-DEF-GHI")) {
            assertEquals(JoinCode.Result.Invalid, JoinCode.decode(text), text)
        }
    }

    @Test
    fun rejectsCodesBeyondTheLastAddress() {
        // ZZZZZZZZ is above 2^32 × 48, so no device could produce it. Give it a correct check letter.
        val check = 'A' + (25 * (1 + 3 + 5 + 7 + 9 + 11 + 15 + 17)) % 26
        assertEquals(JoinCode.Result.Invalid, JoinCode.decode("ZZZZZZZZ$check"))
    }
}
