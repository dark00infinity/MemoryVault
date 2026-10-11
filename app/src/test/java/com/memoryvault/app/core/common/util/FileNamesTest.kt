package com.memoryvault.app.core.common.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileNamesTest {

    @Test
    fun `ordinary names are unchanged`() {
        assertEquals("electricity_bill.png", FileNames.safe("electricity_bill.png"))
        assertEquals("Holiday photo (1).jpg", FileNames.safe("Holiday photo (1).jpg"))
    }

    @Test
    fun `path separators are removed`() {
        // Without separators ".." is just part of a file name, not a way up the directory tree.
        assertEquals("_.._etc_passwd", FileNames.safe("../../etc/passwd"))
        assertFalse(FileNames.safe("a\\b\\c.txt").contains('\\'))
        assertEquals("a_b_c.txt", FileNames.safe("a\\b\\c.txt"))
    }

    @Test
    fun `dot names fall back`() {
        assertEquals("file", FileNames.safe("."))
        assertEquals("file", FileNames.safe(".."))
        assertEquals("file", FileNames.safe("..."))
    }

    @Test
    fun `blank and empty names fall back`() {
        assertEquals("file", FileNames.safe(""))
        assertEquals("file", FileNames.safe("   "))
        assertEquals("note", FileNames.safe("", fallback = "note"))
    }

    @Test
    fun `control characters and quotes are replaced`() {
        val safe = FileNames.safe("bad\u0000name\n\"quoted\".txt")
        assertTrue(safe.none { it.isISOControl() })
        assertFalse(safe.contains('"'))
        assertTrue(safe.endsWith(".txt"))
    }

    @Test
    fun `a name made only of symbols falls back`() {
        assertEquals("file", FileNames.safe("???***"))
    }

    @Test
    fun `emoji are replaced`() {
        val safe = FileNames.safe("trip 😀.jpg")
        assertTrue(safe.endsWith(".jpg"))
        assertTrue(safe.none { Character.isSurrogate(it) })
    }

    @Test
    fun `long names are shortened and keep their extension`() {
        val safe = FileNames.safe("a".repeat(500) + ".pdf", maxLength = 100)
        assertEquals(100, safe.length)
        assertTrue(safe.endsWith(".pdf"))
    }

    @Test
    fun `long names without an extension are shortened`() {
        assertEquals(100, FileNames.safe("b".repeat(500), maxLength = 100).length)
    }

    @Test
    fun `an absurd extension does not take over the name`() {
        val safe = FileNames.safe("report." + "x".repeat(300), maxLength = 50)
        assertTrue(safe.length <= 50)
        assertTrue(safe.isNotEmpty())
    }

    @Test
    fun `non latin names are kept`() {
        assertEquals("बिजली_बिल.png", FileNames.safe("बिजली_बिल.png"))
    }

    @Test
    fun `leading and trailing dots and spaces are trimmed`() {
        assertEquals("hidden", FileNames.safe(" .hidden. "))
    }
}
