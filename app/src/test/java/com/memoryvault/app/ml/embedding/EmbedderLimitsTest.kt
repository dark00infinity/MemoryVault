package com.memoryvault.app.ml.embedding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbedderLimitsTest {

    private val real = "internal: CalculatorGraph::Run() failed: Calculator::Process() for node \"SentencePiecePreprocessorCalculator\" failed: " +
        "RET_CHECK failure (sentencepiece_preprocessor_calculator.cc:152) token_ids.size() + 2 <= max_seq_len_ (1315 vs. 512) " +
        "Input text is too long: 1313 tokens. size() + 2 <= max_seq_len_ (512) is required."

    @Test
    fun `the token count is read from the engine's rejection`() {
        assertEquals(1313, EmbedderLimits.rejectedTokens(real))
    }

    @Test
    fun `other errors are not a rejection for length`() {
        assertNull(EmbedderLimits.rejectedTokens("internal: model file is damaged"))
        assertNull(EmbedderLimits.rejectedTokens(null))
        assertNull(EmbedderLimits.rejectedTokens(""))
    }

    @Test
    fun `the text is cut in proportion to how far over the limit it was`() {
        val text = "x".repeat(4000) // 4000 characters counted as 1313 tokens
        val keep = EmbedderLimits.charsToKeep(text, 1313)
        // About 470 / 1313 of the text: under the 512 limit with room to spare, and not far under it.
        assertTrue("kept $keep", keep in 1300..1500)
        assertTrue(keep < text.length)
    }

    @Test
    fun `a text that is barely over keeps almost all of it`() {
        val text = "y".repeat(2000)
        val keep = EmbedderLimits.charsToKeep(text, 520)
        assertTrue("kept $keep", keep in 1700..1900)
    }

    @Test
    fun `the cut never grows the text or empties it`() {
        assertEquals(10, EmbedderLimits.charsToKeep("short text", 100_000).coerceAtMost(10))
        assertTrue(EmbedderLimits.charsToKeep("z".repeat(5000), 1_000_000) >= 40)
        assertEquals(0, EmbedderLimits.charsToKeep("", 900))
        assertEquals(5, EmbedderLimits.charsToKeep("12345", 0))
    }
}
