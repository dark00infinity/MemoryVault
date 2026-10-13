package com.memoryvault.app.core.common.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlighterTest {

    @Test
    fun `whole words are found case insensitively with their positions`() {
        val text = "Car insurance renews on 13 November. Insurance premium Rs 9,800."
        val ranges = Highlighter.ranges(text, listOf("insurance"))
        assertEquals(listOf("Insurance", "insurance"), ranges.map { text.substring(it) }.sorted())
    }

    @Test
    fun `part of a longer word is not a match`() {
        assertTrue(Highlighter.ranges("reinsurance", listOf("insurance")).isEmpty())
    }

    @Test
    fun `no words or no text gives no ranges`() {
        assertTrue(Highlighter.ranges("some text", emptyList()).isEmpty())
        assertTrue(Highlighter.ranges("", listOf("some")).isEmpty())
    }

    @Test
    fun `works for other scripts`() {
        val text = "बिजली बिल 1,200 रुपये"
        val range = Highlighter.ranges(text, listOf("बिजली")).single()
        assertEquals("बिजली", text.substring(range))
    }

    @Test
    fun `a short text is returned whole`() {
        assertEquals("Rent is Rs 85,000.", Highlighter.excerpt("  Rent is Rs 85,000. ", listOf("rent"), 200))
    }

    @Test
    fun `a long text is cut around the first match at word boundaries`() {
        val text = "alpha ".repeat(60) + "the ELECTRICITY bill is Rs 1,200 due soon " + "omega ".repeat(60)
        val excerpt = Highlighter.excerpt(text, listOf("electricity"), 120)
        assertTrue(excerpt.contains("ELECTRICITY"))
        assertTrue(excerpt.startsWith("…"))
        assertTrue(excerpt.endsWith("…"))
        assertTrue(excerpt.length <= 125)
        val known = setOf("alpha", "the", "ELECTRICITY", "bill", "is", "Rs", "1,200", "due", "soon", "omega")
        assertTrue(excerpt.removePrefix("…").removeSuffix("…").trim().split(" ").all { it in known })
    }

    @Test
    fun `with no match the start of the text is used`() {
        val text = "first words " + "filler ".repeat(100)
        val excerpt = Highlighter.excerpt(text, listOf("missing"), 50)
        assertTrue(excerpt.startsWith("first words"))
        assertTrue(excerpt.endsWith("…"))
    }

    @Test
    fun `text without spaces is cut at the length`() {
        val text = "字".repeat(300)
        val excerpt = Highlighter.excerpt(text, emptyList(), 100)
        assertEquals(100 + 1, excerpt.length)
    }
}

class HighlighterStemTest {

    @Test
    fun `a longer word that starts with the query word is marked too`() {
        val text = "Policy renews on 13 November. Renewal notice follows."
        val marked = Highlighter.ranges(text, listOf("renew")).map { text.substring(it) }
        assertEquals(listOf("renews", "Renewal"), marked)
    }

    @Test
    fun `short words only match whole`() {
        val text = "Her heart rate is 70. Heard it."
        assertEquals(listOf("Her"), Highlighter.ranges(text, listOf("her")).map { text.substring(it) })
    }
}
