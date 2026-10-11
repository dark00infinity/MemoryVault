package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpansionParserTest {

    @Test
    fun `a comma separated reply becomes words`() {
        assertEquals(listOf("flight", "ticket", "boarding"), ExpansionParser.words("flight, ticket, boarding", "where am I flying to"))
    }

    @Test
    fun `words already in the question are left out`() {
        assertEquals(listOf("ticket"), ExpansionParser.words("flying, ticket", "where am I flying to"))
    }

    @Test
    fun `words are lower case without repeats`() {
        assertEquals(listOf("hotel", "booking"), ExpansionParser.words("Hotel, BOOKING, hotel", "where did I stay"))
    }

    @Test
    fun `lines and bullets are handled`() {
        assertEquals(listOf("bank", "balance"), ExpansionParser.words("- bank\n- balance", "how much is left"))
    }

    @Test
    fun `the no answer marker gives nothing`() {
        assertTrue(ExpansionParser.words(NoAnswerDetector.NO_ANSWER_MARKER, "q").isEmpty())
    }

    @Test
    fun `an empty reply gives nothing`() {
        assertTrue(ExpansionParser.words("", "q").isEmpty())
        assertTrue(ExpansionParser.words("   \n ", "q").isEmpty())
    }

    @Test
    fun `a reply that is clearly not a word list gives nothing`() {
        assertTrue(ExpansionParser.words("x ".repeat(500), "q").isEmpty())
    }

    @Test
    fun `at most twelve words are kept`() {
        val reply = (1..30).joinToString(", ") { "word$it" }
        assertEquals(ExpansionParser.MAX_WORDS, ExpansionParser.words(reply, "q").size)
    }

    @Test
    fun `single letters are dropped`() {
        assertEquals(listOf("tax"), ExpansionParser.words("a, b, tax", "q"))
    }

    @Test
    fun `works for another script`() {
        assertEquals(listOf("बिजली", "बिल"), ExpansionParser.words("बिजली, बिल", "भुगतान"))
    }
}
