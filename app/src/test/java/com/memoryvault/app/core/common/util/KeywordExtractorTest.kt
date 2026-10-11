package com.memoryvault.app.core.common.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeywordExtractorTest {

    @Test
    fun `content words are kept and question words dropped`() {
        assertEquals(
            listOf("insurance", "premium", "due"),
            KeywordExtractor.extract("when is my insurance premium due"),
        )
    }

    @Test
    fun `result is lowercase and in original order`() {
        assertEquals(listOf("hotel", "booking"), KeywordExtractor.extract("Hotel BOOKING"))
    }

    @Test
    fun `duplicates are removed`() {
        assertEquals(listOf("bill"), KeywordExtractor.extract("bill bill BILL"))
    }

    @Test
    fun `short words are dropped but short numbers are kept`() {
        assertEquals(listOf("12"), KeywordExtractor.extract("is it on 12"))
        assertEquals(emptyList<String>(), KeywordExtractor.extract("is it on to"))
    }

    @Test
    fun `reference codes and account numbers stay in one piece`() {
        assertEquals(listOf("reference", "lv-5521"), KeywordExtractor.extract("reference LV-5521?"))
        assertEquals(listOf("account", "4821", "7733"), KeywordExtractor.extract("account 4821 7733"))
    }

    @Test
    fun `punctuation does not end up in keywords`() {
        assertEquals(listOf("passport", "number"), KeywordExtractor.extract("\"passport\", number!?"))
    }

    @Test
    fun `date words are not keywords`() {
        assertEquals(listOf("bill"), KeywordExtractor.extract("bill from yesterday"))
        assertEquals(listOf("documents"), KeywordExtractor.extract("documents uploaded on 12 oct").filter { it == "documents" })
        assertTrue(KeywordExtractor.extract("12 oct").none { it == "oct" })
    }

    @Test
    fun `blank and empty queries give nothing`() {
        assertEquals(emptyList<String>(), KeywordExtractor.extract(""))
        assertEquals(emptyList<String>(), KeywordExtractor.extract("   \n\t "))
        assertEquals(emptyList<String>(), KeywordExtractor.extract("?!... --- ***"))
    }

    @Test
    fun `too many keywords keeps the longest in original order`() {
        val result = KeywordExtractor.extract("alpha bravo charlie delta echoes foxtrot golfing hotels", max = 3)
        assertEquals(3, result.size)
        assertEquals(listOf("charlie", "foxtrot", "golfing"), result)
    }

    @Test
    fun `non positive max gives nothing`() {
        assertEquals(emptyList<String>(), KeywordExtractor.extract("electricity bill", max = 0))
    }

    @Test
    fun `non latin scripts are tokenised`() {
        assertEquals(listOf("बिजली", "बिल"), KeywordExtractor.extract("बिजली बिल"))
        assertEquals(listOf("电费账单"), KeywordExtractor.extract("电费账单"))
    }

    @Test
    fun `sql wildcards and quotes never appear in keywords`() {
        val result = KeywordExtractor.extract("100% bill_ '; DROP TABLE memories;--")
        assertTrue(result.none { it.contains('%') || it.contains('\'') || it.contains(';') })
    }

    @Test
    fun `very long input is handled`() {
        val text = (1..20_000).joinToString(" ") { "word$it" }
        val result = KeywordExtractor.extract(text)
        assertEquals(6, result.size)
    }
}
