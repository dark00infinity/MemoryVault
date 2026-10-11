package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuilderTest {

    private val promptBuilder = com.memoryvault.app.testing.TestDates.promptBuilder()

    @Test
    fun `prompt contains system instructions`() {
        val prompt = promptBuilder.buildPrompt("test question", emptyList(), emptyList())
        assertTrue(prompt.contains("Answer the question"))
        assertTrue(prompt.contains("ONLY the context below"))
        assertTrue(prompt.contains(NoAnswerDetector.NO_ANSWER_MARKER))
    }

    @Test
    fun `prompt contains question`() {
        val prompt = promptBuilder.buildPrompt("Where are my keys?", emptyList(), emptyList())
        assertTrue(prompt.contains("Where are my keys?"))
    }

    @Test
    fun `prompt includes context from chunks`() {
        val chunk = Chunk(id = "c1", text = "Car keys are in the blue drawer.", fileId = "f1", chunkIndex = 0)
        val memory = MemoryItem(
            id = "f1",
            filename = "keys.jpg",
            title = "Keys",
            uploadDate = 0,
            modifiedDate = 0,
            mimeType = "image/jpeg",
            size = 100,
            type = MemoryType.IMAGE,
            status = MemoryStatus.READY,
        )
        val prompt = promptBuilder.buildPrompt("Where are my keys?", listOf(chunk), listOf(memory))
        assertTrue(prompt.contains("Car keys are in the blue drawer."))
        assertTrue(prompt.contains("keys.jpg"))
    }

    @Test
    fun `prompt includes user notes`() {
        val memory = MemoryItem(
            id = "f1",
            filename = "keys.jpg",
            title = "Keys",
            uploadDate = 0,
            modifiedDate = 0,
            mimeType = "image/jpeg",
            size = 100,
            userNote = "My car keys are inside this blue drawer.",
            type = MemoryType.IMAGE,
            status = MemoryStatus.READY,
        )
        val prompt = promptBuilder.buildPrompt("Where are my keys?", emptyList(), listOf(memory))
        assertTrue(prompt.contains("My car keys are inside this blue drawer."))
        assertTrue(prompt.contains("<user_notes>"))
    }

    @Test
    fun `buildSources returns distinct sources by file id`() {
        val chunk1 = Chunk(id = "c1", text = "text1", fileId = "f1", chunkIndex = 0)
        val chunk2 = Chunk(id = "c2", text = "text2", fileId = "f1", chunkIndex = 1)
        val chunk3 = Chunk(id = "c3", text = "text3", fileId = "f2", chunkIndex = 0)
        val mem1 = MemoryItem(id = "f1", filename = "a.pdf", title = "A", uploadDate = 0, modifiedDate = 0, mimeType = "application/pdf", size = 0)
        val mem2 = MemoryItem(id = "f2", filename = "b.txt", title = "B", uploadDate = 0, modifiedDate = 0, mimeType = "text/plain", size = 0)
        val sources = promptBuilder.buildSources(listOf(chunk1, chunk2, chunk3), listOf(mem1, mem2))
        assertEquals(2, sources.size)
    }

    @Test
    fun `buildSources returns empty for no matching memories`() {
        val chunk = Chunk(id = "c1", text = "text", fileId = "f1", chunkIndex = 0)
        val sources = promptBuilder.buildSources(listOf(chunk), emptyList())
        assertTrue(sources.isEmpty())
    }

    private val fixedNow = java.util.Calendar.getInstance().apply {
        set(2026, java.util.Calendar.OCTOBER, 11, 9, 0, 0)
    }.timeInMillis

    @Test
    fun `prompt states today's date`() {
        val prompt = promptBuilder.buildPrompt("q", emptyList(), emptyList(), nowMillis = fixedNow)
        assertTrue(prompt.contains("Today is Sunday, 11 October 2026"))
    }

    @Test
    fun `each source shows the date it was saved`() {
        val saved = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.OCTOBER, 10, 15, 0, 0)
        }.timeInMillis
        val chunk = Chunk(id = "c1", text = "Amount due Rs 1,284.50", fileId = "f1", chunkIndex = 0)
        val memory = MemoryItem(
            id = "f1", filename = "bill.png", title = "bill", uploadDate = saved, modifiedDate = saved,
            mimeType = "image/png", size = 0, capturedDate = saved,
        )
        val prompt = promptBuilder.buildPrompt("q", listOf(chunk), listOf(memory), nowMillis = fixedNow)
        assertTrue(prompt.contains("(Source: bill.png, saved 10 Oct 2026)"))
    }

    @Test
    fun `date note is included when given`() {
        val prompt = promptBuilder.buildPrompt(
            "q", emptyList(), emptyList(), dateNote = "Nothing was saved on 12 Oct 2025.", nowMillis = fixedNow,
        )
        assertTrue(prompt.contains("Nothing was saved on 12 Oct 2025."))
    }

    @Test
    fun `dates in context are labelled relative to today`() {
        val chunk = Chunk(id = "c1", text = "Due date: 12 October 2026", fileId = "f1", chunkIndex = 0)
        val prompt = promptBuilder.buildPrompt("is it overdue", listOf(chunk), emptyList(), nowMillis = fixedNow)
        assertTrue(prompt.contains("Due date: 12 October 2026 (tomorrow)"))
    }
}
