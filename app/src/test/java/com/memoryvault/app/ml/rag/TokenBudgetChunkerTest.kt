package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenBudgetChunkerTest {

    private val chunker = TokenBudgetChunker()
    private val limit = TokenBudgetChunker.DEFAULT_MAX_TOKENS - TokenBudgetChunker.DEFAULT_PREFIX_TOKENS

    private val prose = "The quarterly review covered the vendor shortlist, the office seating plan and the travel policy. "
    private val bill = "Invoice 2026-0431 GST 18% Amount Rs 45,000.00 Ref HL-884210 PNR 4521897650 Due 05/12/2026 A/c 0012345678 "
    private val hindi = "बिजली का बिल उपभोक्ता संख्या ११००२३४ देय राशि १२८४ रुपये अंतिम तिथि पाँच दिसंबर दो हज़ार छब्बीस। "

    private fun assertAllFit(chunks: List<String>) {
        chunks.forEach { assertTrue("a chunk of ${it.length} characters is ${TokenEstimate.tokens(it)} estimated tokens (limit $limit)", TokenEstimate.tokens(it) <= limit) }
    }

    @Test
    fun `short text is one chunk`() {
        assertEquals(listOf("Rent is Rs 20,000."), chunker.split("Rent is Rs 20,000."))
    }

    @Test
    fun `blank text gives nothing`() {
        assertTrue(chunker.split("").isEmpty())
        assertTrue(chunker.split("  \n\t ").isEmpty())
    }

    @Test
    fun `long English prose is cut into chunks that fit`() {
        val chunks = chunker.split(prose.repeat(80))
        assertTrue(chunks.size > 1)
        assertAllFit(chunks)
    }

    @Test
    fun `a long bill is cut into smaller chunks than prose, because its numbers use more tokens`() {
        val text = bill.repeat(60)
        val chunks = chunker.split(text)
        assertAllFit(chunks)
        // The measured limit for a bill on the phone is about 1,100-1,200 characters.
        assertTrue("longest chunk ${chunks.maxOf { it.length }}", chunks.maxOf { it.length } <= 1_100)
        val proseChunks = chunker.split(prose.repeat(80))
        assertTrue(proseChunks.maxOf { it.length } > chunks.maxOf { it.length })
    }

    @Test
    fun `long Devanagari text is cut into chunks that fit`() {
        val chunks = chunker.split(hindi.repeat(60))
        assertAllFit(chunks)
        assertTrue(chunks.size > 1)
    }

    @Test
    fun `chunks stay under the lengths measured on the phone`() {
        // The phone rejected 2,000 characters of prose and 1,250 of a bill.
        assertTrue(chunker.split(prose.repeat(200)).all { it.length < 1_700 })
        assertTrue(chunker.split(bill.repeat(200)).all { it.length < 1_200 })
    }

    @Test
    fun `nothing is repeated from one chunk to the next`() {
        val sentences = (1..200).map { "Sentence number $it ends here." }
        val chunks = chunker.split(sentences.joinToString(" "))
        val words = chunks.flatMap { it.split(' ') }
        // Every numbered sentence appears exactly once in the chunks, in order.
        val numbers = Regex("""number (\d+)""").findAll(chunks.joinToString(" ")).map { it.groupValues[1].toInt() }.toList()
        assertEquals((1..200).toList(), numbers)
        assertFalse(words.isEmpty())
    }

    @Test
    fun `all the text is kept`() {
        val text = (1..150).joinToString("\n\n") { "Paragraph $it: " + prose }
        val joined = chunker.split(text).joinToString(" ")
        for (i in 1..150) assertTrue("paragraph $i is missing", joined.contains("Paragraph $i:"))
    }

    @Test
    fun `a paragraph is not cut when it fits, and chunks end at paragraph boundaries`() {
        val paragraph = prose.repeat(5).trim()
        val chunks = chunker.split(listOf(paragraph, paragraph, paragraph, paragraph, paragraph, paragraph).joinToString("\n\n"))
        assertTrue(chunks.size > 1)
        chunks.forEach { chunk -> assertTrue("a chunk holds whole paragraphs", chunk.split("\n\n").all { it == paragraph }) }
    }

    @Test
    fun `a run of text with no boundary is cut by size`() {
        val chunks = chunker.split("x".repeat(20_000))
        assertAllFit(chunks)
        assertEquals(20_000, chunks.sumOf { it.length })
    }

    @Test
    fun `a surrogate pair is never cut in two`() {
        val emoji = "\uD83D\uDE00" // 😀
        val chunks = chunker.split(emoji.repeat(5_000))
        chunks.forEach { chunk ->
            assertFalse(chunk.first().isLowSurrogate())
            assertFalse(chunk.last().isHighSurrogate())
        }
        assertEquals(10_000, chunks.sumOf { it.length })
    }

    @Test
    fun `the character chunker is still the default and records its version`() {
        val chunker = Chunker()
        assertEquals(1, chunker.version)
        chunker.useTokenBudget = true
        assertEquals(2, chunker.version)
        val chunks = chunker.chunk(bill.repeat(60), "f")
        assertTrue(chunks.all { TokenEstimate.tokens(it.text) <= limit })
        assertEquals((chunks.indices).toList(), chunks.map { it.chunkIndex })
    }

    @Test
    fun `the estimate tells prose, bills and Hindi apart`() {
        assertEquals(TokenEstimate.PROSE, TokenEstimate.charsPerToken(prose), 0.0)
        assertEquals(TokenEstimate.NUMERIC, TokenEstimate.charsPerToken(bill), 0.0)
        assertEquals(TokenEstimate.DEVANAGARI, TokenEstimate.charsPerToken(hindi), 0.0)
    }
}
