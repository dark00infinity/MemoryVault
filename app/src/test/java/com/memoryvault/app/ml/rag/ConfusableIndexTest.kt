package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfusableIndexTest {

    private fun index(vararg words: String) = ConfusableIndex(words.toList())

    @Test
    fun `a misread identifier is found under its saved spelling`() {
        val saved = index("1o1", "l01", "10lx", "meeting")
        assertEquals(listOf("1o1", "l01"), saved.variants("101"))
    }

    @Test
    fun `the word itself is not its own variant`() {
        assertTrue(index("101").variants("101").isEmpty())
    }

    @Test
    fun `words without digits are not matched`() {
        val saved = index("lll", "lil", "ill")
        assertTrue(saved.variants("ill").isEmpty())
        assertTrue(saved.variants("lil").isEmpty())
    }

    @Test
    fun `unrelated identifiers do not match`() {
        assertTrue(index("5522", "q8ztr").variants("5521").isEmpty())
    }

    @Test
    fun `letters and digits that look alike are folded in mixed identifiers`() {
        assertEquals(listOf("qw8z0r"), index("qw8z0r").variants("qw8zor"))
    }

    @Test
    fun `an injected fold is used`() {
        val shouting = ConfusableIndex(listOf("a1", "A1"), fold = { it.lowercase() })
        assertEquals(listOf("A1"), shouting.variants("a1"))
    }

    @Test
    fun `fold maps look alikes and ignores case`() {
        assertEquals("lol", ConfusableIndex.foldLookAlikes("101"))
        assertEquals("lol", ConfusableIndex.foldLookAlikes("1O1"))
        assertEquals("lol", ConfusableIndex.foldLookAlikes("I0I"))
    }
}
