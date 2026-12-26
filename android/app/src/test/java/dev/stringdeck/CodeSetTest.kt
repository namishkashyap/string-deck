package dev.stringdeck.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeSetTest {
    @Test fun `codes in any order make a set`() {
        val c = CodeSet()
        assertTrue(c.add("SD1/2/2/0A1B2C3D/BB"))
        assertFalse("the same code again", c.add("SD1/2/2/0A1B2C3D/BB"))
        assertFalse(c.done)
        assertTrue(c.add("SD1/1/2/0A1B2C3D/AA"))
        assertTrue(c.done)
        assertEquals(listOf("SD1/1/2/0A1B2C3D/AA", "SD1/2/2/0A1B2C3D/BB"), c.got.toSortedMap().values.toList())
    }

    @Test fun `another set starts over and other codes are ignored`() {
        val c = CodeSet()
        c.add("SD1/1/2/0A1B2C3D/AA")
        assertFalse(c.add("https://example.com"))
        assertFalse(c.add("SD1/3/2/0A1B2C3D/AA"))
        assertTrue(c.add("SD1/1/3/FFFFFFFF/ZZ"))
        assertEquals(1, c.got.size)
        assertEquals(3, c.total)
    }
}
