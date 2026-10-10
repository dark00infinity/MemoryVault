package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuilderTest {

    private val promptBuilder = PromptBuilder()

    @Test
    fun `prompt contains system instructions`() {
        val prompt = promptBuilder.buildPrompt("test question", emptyList(), emptyList())
        assertTrue(prompt.contains("offline memory assistant"))
        assertTrue(prompt.contains("ONLY using the provided context"))
        assertTrue(prompt.contains("couldn't find"))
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
}
