package com.memoryvault.app.core.data

import com.memoryvault.app.core.data.room.FtsQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FtsQueryTest {

    @Test
    fun `a word of four or more letters also matches longer words`() {
        assertEquals("\"bill*\"", FtsQuery.term("bill"))
        assertEquals("\"insurance*\"", FtsQuery.term("insurance"))
    }

    @Test
    fun `short words and numbers match exactly`() {
        assertEquals("\"my\"", FtsQuery.term("my"))
        assertEquals("\"50\"", FtsQuery.term("50"))
        assertEquals("\"rs\"", FtsQuery.term("rs"))
    }

    @Test
    fun `quotes and asterisks the user typed are removed`() {
        assertEquals("\"say hi*\"", FtsQuery.phrase("say \"hi\""))
        assertEquals("\"bill*\"", FtsQuery.term("bi*ll\""))
        assertEquals("\"bill*\"", FtsQuery.term("\"bill\"*"))
    }

    @Test
    fun `query syntax typed by the user stays inside the quotes`() {
        // Inside a quoted phrase these are only words.
        assertEquals("\"a OR b*\"", FtsQuery.phrase("a OR b"))
        assertEquals("\"NEAR*\"", FtsQuery.term("NEAR"))
        assertEquals("\"-secret*\"", FtsQuery.term("-secret"))
    }

    @Test
    fun `a word that ends in a symbol is not a prefix`() {
        assertEquals("\"50%\"", FtsQuery.term("50%"))
        assertEquals("\"a-\"", FtsQuery.term("a-"))
    }

    @Test
    fun `only punctuation has nothing to search for`() {
        assertNull(FtsQuery.term("..."))
        assertNull(FtsQuery.term("\"\""))
        assertNull(FtsQuery.term("   "))
        assertNull(FtsQuery.phrase("- * -"))
    }

    @Test
    fun `a phrase collapses whitespace`() {
        assertEquals("\"insurance policy*\"", FtsQuery.phrase("  insurance \t policy\n"))
    }

    @Test
    fun `an identifier keeps its punctuation for the table's tokenizer to split`() {
        assertEquals("\"AI-101*\"", FtsQuery.term("AI-101"))
    }

    @Test
    fun `devanagari passes through and a word ending in a vowel sign is not a prefix`() {
        // The last character of this word is a vowel sign (not a letter), so it is matched exactly.
        assertEquals("\"बिजली\"", FtsQuery.term("बिजली"))
        // One that ends in a letter (here a consonant) is a prefix like any other word.
        assertEquals("\"बिजलीघर*\"", FtsQuery.term("बिजलीघर"))
    }
}
