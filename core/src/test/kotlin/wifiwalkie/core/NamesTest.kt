package wifiwalkie.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NamesTest {
    @Test
    fun `trims and collapses spaces`() {
        assertEquals("Travis N", Names.clean("  Travis \t  N  "))
    }

    @Test
    fun `cuts long names`() {
        assertEquals("A".repeat(Names.MAX_LENGTH), Names.clean("A".repeat(40)))
    }

    @Test
    fun `emoji never push a name past the byte limit`() {
        val name = Names.clean("🌮".repeat(30))
        assertTrue(name.toByteArray(Charsets.UTF_8).size <= Message.MAX_NAME_BYTES)
        assertEquals(16, name.codePointCount(0, name.length))
        Message.Hello(1, name)   // doesn't throw
    }
}
