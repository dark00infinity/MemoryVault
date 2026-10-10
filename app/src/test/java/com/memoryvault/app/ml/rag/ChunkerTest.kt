package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkerTest {

    private val chunker = Chunker()

    @Test
    fun `empty text returns empty list`() {
        val result = chunker.chunk("", "file1")
        assertTrue(result.isEmpty())
    }

    @Test
    fun `blank text returns empty list`() {
        val result = chunker.chunk("   \n  \t  ", "file1")
        assertTrue(result.isEmpty())
    }

    @Test
    fun `short text returns single chunk`() {
        val text = "This is a short text."
        val result = chunker.chunk(text, "file1")
        assertEquals(1, result.size)
        assertEquals("file1", result[0].fileId)
        assertEquals(0, result[0].chunkIndex)
    }

    @Test
    fun `long text is split into multiple chunks`() {
        val paragraph = "This is a paragraph with some content. ".repeat(100)
        val text = paragraph.repeat(3)
        val result = chunker.chunk(text, "file1")
        assertTrue(result.size > 1)
        result.forEach { chunk ->
            assertTrue(chunk.text.isNotBlank())
            assertEquals("file1", chunk.fileId)
        }
    }

    @Test
    fun `chunks have sequential indices`() {
        val text = "Sentence one. Sentence two. ".repeat(200)
        val result = chunker.chunk(text, "file1")
        for (i in result.indices) {
            assertEquals(i, result[i].chunkIndex)
        }
    }

    @Test
    fun `chunks have unique ids`() {
        val text = "Some text. ".repeat(300)
        val result = chunker.chunk(text, "file1")
        val ids = result.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `overlap is applied between consecutive chunks`() {
        val text = (0..500).joinToString(". ") { "Paragraph $it with some content here" }
        val result = chunker.chunk(text, "file1")
        if (result.size > 1) {
            // The end of chunk[i-1] should appear at the start of chunk[i] (overlap)
            val prevEnd = result[0].text.takeLast(30)
            assertTrue(
                "Expected overlap between chunks",
                result[1].text.contains(prevEnd.take(15)),
            )
        }
    }

    @Test
    fun `carriage returns are normalized`() {
        val text = "Line one\r\nLine two\rLine three"
        val result = chunker.chunk(text, "file1")
        assertTrue(result.isNotEmpty())
        assertTrue(!result[0].text.contains("\r"))
    }
}
