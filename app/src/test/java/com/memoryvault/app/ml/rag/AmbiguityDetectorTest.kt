package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.text.WeightedWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmbiguityDetectorTest {

    private val insurance = WeightedWord("insurance", 2.0)
    private val policy = WeightedWord("policy", 2.0)
    private val car = WeightedWord("car", 3.0)

    @Test
    fun `items that all hold every question word are ambiguous`() {
        val scores = mapOf("car.txt" to 4.0, "bike.txt" to 4.0, "health.txt" to 4.0)
        assertEquals(listOf("car.txt", "bike.txt", "health.txt").toSet(), AmbiguityDetector.candidates(scores, listOf(insurance, policy))!!.toSet())
    }

    @Test
    fun `a word only one item holds breaks the tie`() {
        val scores = mapOf("car.txt" to 7.0, "bike.txt" to 4.0, "health.txt" to 4.0)
        assertNull(AmbiguityDetector.candidates(scores, listOf(insurance, policy, car)))
    }

    @Test
    fun `one matching item is not ambiguous`() {
        assertNull(AmbiguityDetector.candidates(mapOf("health.txt" to 4.0), listOf(insurance, policy)))
    }

    @Test
    fun `items that each hold only part of the question are not called ambiguous`() {
        // Two items share one word each; neither covers the question, so this is weak evidence, not a tie to report.
        val scores = mapOf("a.txt" to 2.0, "b.txt" to 2.0)
        assertNull(AmbiguityDetector.candidates(scores, listOf(insurance, policy)))
    }

    @Test
    fun `no informative word means nothing to compare`() {
        assertNull(AmbiguityDetector.candidates(mapOf("a" to 1.0, "b" to 1.0), emptyList()))
    }

    @Test
    fun `too many tied items are not named`() {
        val scores = (1..6).associate { "item$it" to 4.0 }
        assertNull(AmbiguityDetector.candidates(scores, listOf(insurance, policy)))
    }

    @Test
    fun `a clearly weaker third item is left out`() {
        val scores = mapOf("a" to 4.0, "b" to 3.9, "c" to 3.0)
        assertEquals(listOf("a", "b"), AmbiguityDetector.candidates(scores, listOf(insurance, policy)))
    }
}
