package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.text.WordTokenizer
import com.memoryvault.app.testing.TestDates
import com.memoryvault.app.testing.TestDates.at
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class TemporalIntentTest {

    private val resolver = TestDates.resolver(Locale.US)

    private fun detect(question: String): TemporalIntent.Detection {
        val words = WordTokenizer.words(question)
        val mention = resolver.resolve(question, at(2026, Calendar.DECEMBER, 6))
        return TemporalIntent.detect(words, mention)
    }

    @Test
    fun `detects latest superlative modifiers`() {
        assertEquals(TemporalIntent.Order.LATEST, detect("let me know my last train booked").order)
        assertEquals(TemporalIntent.Order.LATEST, detect("what is my latest electricity bill").order)
        assertEquals(TemporalIntent.Order.LATEST, detect("show my most recent flight").order)
        assertEquals(TemporalIntent.Order.LATEST, detect("newest receipt").order)
    }

    @Test
    fun `detects earliest superlative modifiers`() {
        assertEquals(TemporalIntent.Order.EARLIEST, detect("show my earliest train booked").order)
        assertEquals(TemporalIntent.Order.EARLIEST, detect("oldest gas bill").order)
    }

    @Test
    fun `ignores last when it belongs to a resolved date phrase`() {
        assertEquals(TemporalIntent.Order.NONE, detect("what did I save last week").order)
        assertEquals(TemporalIntent.Order.NONE, detect("what was my gas bill last month").order)
        assertEquals(TemporalIntent.Order.NONE, detect("receipt from last friday").order)
    }

    @Test
    fun `strips ordering words without corrupting the topic`() {
        val q = "let me know my last train booked"
        val words = WordTokenizer.words(q)
        val det = TemporalIntent.detect(words, null)
        assertEquals("let me know my train booked", TemporalIntent.stripModifiers(q, words, det.modifierIndices))
    }

    @Test
    fun `leaves non-ordering phrases like first school untouched`() {
        assertEquals(TemporalIntent.Order.NONE, detect("what is the name of my first school").order)
    }
}
