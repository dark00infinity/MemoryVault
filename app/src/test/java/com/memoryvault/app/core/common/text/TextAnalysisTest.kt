package com.memoryvault.app.core.common.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class WordTokenizerTest {

    private fun texts(text: String, locale: Locale = Locale.ROOT) = WordTokenizer.words(text, locale).map { it.text }

    @Test
    fun `plain words are lower cased in order`() {
        assertEquals(listOf("hotel", "booking", "lakeview"), texts("Hotel BOOKING, Lakeview!"))
    }

    @Test
    fun `positions point back into the original text`() {
        val text = "  Aman lives in Pune"
        for (word in WordTokenizer.words(text)) {
            assertEquals(word.text, text.substring(word.start, word.end).lowercase())
        }
    }

    @Test
    fun `punctuation and symbols are not words`() {
        assertEquals(emptyList<String>(), texts("?!... --- *** ,,, ()"))
        assertEquals(emptyList<String>(), texts(""))
        assertEquals(emptyList<String>(), texts("   \n\t "))
    }

    @Test
    fun `an apostrophe splits a word`() {
        assertEquals(listOf("yesterday", "s", "bill"), texts("yesterday's bill"))
        assertEquals(listOf("yesterday", "s"), texts("yesterday’s"))
    }

    @Test
    fun `numbers with separators stay whole`() {
        assertEquals(listOf("1,284.50"), texts("1,284.50"))
        assertEquals(listOf("12", "10", "2026"), texts("12/10/2026"))
    }

    @Test
    fun `codes with a hyphen split into their parts`() {
        assertEquals(listOf("lv", "5521"), texts("LV-5521"))
    }

    @Test
    fun `devanagari words keep their vowel signs`() {
        assertEquals(listOf("बिजली", "बिल"), texts("बिजली बिल"))
    }

    @Test
    fun `accented words are kept`() {
        assertEquals(listOf("enregistré", "août"), texts("enregistré août"))
    }

    @Test
    fun `chinese text is split into words`() {
        val words = texts("电费账单已经支付", Locale.CHINESE)
        assertTrue(words.isNotEmpty())
        assertEquals("电费账单已经支付", words.joinToString(""))
    }

    @Test
    fun `emoji are not words`() {
        assertEquals(listOf("done"), texts("done 😀"))
    }

    @Test
    fun `a very long text is tokenised quickly`() {
        val text = "word ".repeat(100_000)
        val start = System.nanoTime()
        assertEquals(100_000, WordTokenizer.words(text).size)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 3_000)
    }
}

class KeywordWeightingTest {

    private fun freq(vararg pairs: Pair<String, Int>) = linkedMapOf(*pairs)

    @Test
    fun `words found nowhere are dropped`() {
        val result = KeywordWeighting.select(freq("insurance" to 2, "xyzzy" to 0), totalDocuments = 50)
        assertEquals(listOf("insurance"), result.map { it.word })
    }

    @Test
    fun `rarer words weigh more`() {
        val result = KeywordWeighting.select(freq("rare" to 1, "usual" to 10), totalDocuments = 100)
        assertEquals(listOf("rare", "usual"), result.map { it.word })
        assertTrue(result[0].weight > result[1].weight)
    }

    @Test
    fun `words in most items are filler once there is enough data`() {
        val result = KeywordWeighting.select(freq("the" to 80, "bill" to 5), totalDocuments = 100)
        assertEquals(listOf("bill"), result.map { it.word })
    }

    @Test
    fun `the filler rule is not applied to a tiny collection`() {
        val result = KeywordWeighting.select(freq("note" to 3, "bill" to 1), totalDocuments = 4)
        assertEquals(setOf("note", "bill"), result.map { it.word }.toSet())
    }

    @Test
    fun `a word exactly at the share limit is kept`() {
        val result = KeywordWeighting.select(freq("half" to 50), totalDocuments = 100)
        assertEquals(1, result.size)
    }

    @Test
    fun `single letters are dropped but single digits are kept`() {
        val result = KeywordWeighting.select(freq("a" to 3, "5" to 3, "abc" to 3), totalDocuments = 100)
        assertEquals(setOf("5", "abc"), result.map { it.word }.toSet())
    }

    @Test
    fun `two letter words of spaced scripts are dropped but numbers and ideographs are kept`() {
        val result = KeywordWeighting.select(freq("ai" to 2, "42" to 2, "电费" to 2, "ab1" to 2), totalDocuments = 100)
        assertEquals(setOf("42", "电费", "ab1"), result.map { it.word }.toSet())
    }

    @Test
    fun `at most max words are returned the most informative ones`() {
        val input = linkedMapOf<String, Int>()
        (1..20).forEach { input["w$it"] = it }
        val result = KeywordWeighting.select(input, totalDocuments = 100, max = 3)
        assertEquals(listOf("w1", "w2", "w3"), result.map { it.word })
    }

    @Test
    fun `equal weights keep question order`() {
        val result = KeywordWeighting.select(freq("zeta" to 2, "alpha" to 2, "mid" to 2), totalDocuments = 100)
        assertEquals(listOf("zeta", "alpha", "mid"), result.map { it.word })
    }

    @Test
    fun `an empty collection or no words gives nothing`() {
        assertTrue(KeywordWeighting.select(freq("a1" to 1), totalDocuments = 0).isEmpty())
        assertTrue(KeywordWeighting.select(emptyMap(), totalDocuments = 10).isEmpty())
        assertTrue(KeywordWeighting.select(freq("a1" to 1), totalDocuments = 10, max = 0).isEmpty())
    }

    @Test
    fun `weights are positive and shrink as a word gets commoner`() {
        var previous = Double.MAX_VALUE
        for (df in 1..50) {
            val w = KeywordWeighting.weight(df, 100)
            assertTrue(w > 0)
            assertTrue(w < previous)
            previous = w
        }
    }

    @Test
    fun `a word in every item still has a positive weight`() {
        assertTrue(KeywordWeighting.weight(10, 10) > 0)
    }

    @Test
    fun `works the same for any script`() {
        val result = KeywordWeighting.select(freq("बिजली" to 1, "का" to 40), totalDocuments = 100)
        assertEquals("बिजली", result.first().word)
        assertFalse(result.any { it.word.isEmpty() })
    }

    @Test
    fun `a rare word is telling and a frequent word is not`() {
        val rare = WeightedWord("insurance", KeywordWeighting.weight(1, 100))
        val frequent = WeightedWord("my", KeywordWeighting.weight(30, 100))
        assertTrue(KeywordWeighting.isTelling(rare, 100))
        assertFalse(KeywordWeighting.isTelling(frequent, 100))
    }

    @Test
    fun `telling needs a collection`() {
        assertFalse(KeywordWeighting.isTelling(WeightedWord("x", 5.0), 0))
    }

    @Test
    fun `a word in one of a few items is telling`() {
        assertTrue(KeywordWeighting.isTelling(WeightedWord("a", KeywordWeighting.weight(1, 30)), 30))
    }
}
