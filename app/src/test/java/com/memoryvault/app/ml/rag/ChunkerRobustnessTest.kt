package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkerRobustnessTest {

    private val chunker = Chunker()

    @Test
    fun `text with no separators is still split`() {
        val chunks = chunker.chunk("a".repeat(10_000), "f")
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.text.isNotBlank() })
    }

    @Test
    fun `chunk size stays bounded for ordinary prose`() {
        val text = (1..2_000).joinToString(" ") { "Sentence number $it talks about something." }
        val chunks = chunker.chunk(text, "f")
        assertTrue(chunks.size > 5)
        // target 2000 chars, plus up to 20% overlap, plus slack for the splitting rules
        assertTrue("longest chunk was ${chunks.maxOf { it.text.length }}", chunks.all { it.text.length <= 5_000 })
    }

    @Test
    fun `no sentence is lost`() {
        // The full stop between two sentences is the split point and may be dropped at a chunk
        // edge, so check the words of every sentence rather than its final punctuation.
        val sentences = (1..400).map { "Fact number $it is stored here" }
        val chunks = chunker.chunk(sentences.joinToString(". ") + ".", "f")
        val all = chunks.joinToString("\n") { it.text }
        sentences.forEach { assertTrue("missing: $it", all.contains(it)) }
    }

    @Test
    fun `emoji are never split in half`() {
        val text = "😀".repeat(5_000) // 5000 smileys, 10000 UTF-16 units, no separators
        val chunks = chunker.chunk(text, "f")
        assertTrue(chunks.size > 1)
        chunks.forEach { chunk ->
            val t = chunk.text
            assertFalse("starts with a lone low surrogate", Character.isLowSurrogate(t.first()))
            assertFalse("ends with a lone high surrogate", Character.isHighSurrogate(t.last()))
        }
    }

    @Test
    fun `text without spaces such as Chinese is split`() {
        val chunks = chunker.chunk("电费账单".repeat(2_000), "f")
        assertTrue(chunks.size > 1)
    }

    @Test
    fun `newline only text is blank`() {
        assertTrue(chunker.chunk("\n\n\n\n", "f").isEmpty())
        assertTrue(chunker.chunk("\r\n\r\n", "f").isEmpty())
    }

    @Test
    fun `a single very long line is split on sentence boundaries when possible`() {
        val text = "This is a sentence. ".repeat(500)
        val chunks = chunker.chunk(text, "f")
        assertTrue(chunks.size > 1)
        assertTrue(chunks.dropLast(1).all { it.text.endsWith(".") || it.text.length < 2_600 })
    }

    @Test
    fun `a megabyte of text is chunked quickly`() {
        val text = "Lorem ipsum dolor sit amet, consectetur adipiscing elit. ".repeat(18_000) // ~1 MB
        val start = System.nanoTime()
        val chunks = chunker.chunk(text, "f")
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue(chunks.size > 100)
        assertTrue("took $ms ms", ms < 5_000)
    }

    @Test
    fun `chunk text is trimmed`() {
        val chunks = chunker.chunk("   padded text   ", "f")
        assertEquals("padded text", chunks.single().text)
    }

    @Test
    fun `file id is copied to every chunk`() {
        val chunks = chunker.chunk("Some text. ".repeat(500), "my-file")
        assertTrue(chunks.all { it.fileId == "my-file" })
    }

    @Test
    fun `chunking the same text twice gives the same text but fresh ids`() {
        val text = "Repeatable sentence here. ".repeat(300)
        val a = chunker.chunk(text, "f")
        val b = chunker.chunk(text, "f")
        assertEquals(a.map { it.text }, b.map { it.text })
        assertTrue(a.map { it.id }.intersect(b.map { it.id }.toSet()).isEmpty())
    }

    @Test
    fun `text exactly at the target size is one chunk`() {
        val chunks = chunker.chunk("x".repeat(2_000), "f")
        assertEquals(1, chunks.size)
    }

    @Test
    fun `control characters and null bytes do not break chunking`() {
        val chunks = chunker.chunk("a\u0000b\u0001c ".repeat(1_000), "f")
        assertTrue(chunks.isNotEmpty())
    }
}
