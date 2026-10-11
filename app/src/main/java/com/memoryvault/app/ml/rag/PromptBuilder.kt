package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.Source
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PromptBuilder @Inject constructor() {

    // Kept short: every prompt token costs on-device prefill time.
    private val systemPrompt = """
        Answer the question using ONLY the context below.
        If the context does not mention what is asked, reply exactly: "I couldn't find this information in your stored memories."
        Write plain text only: no markdown, no asterisks, no em dashes.
    """.trimIndent()

    fun buildPrompt(
        question: String,
        chunks: List<Chunk>,
        memories: List<MemoryItem>,
    ): String {
        val contextBlock = buildString {
            if (chunks.isNotEmpty()) {
                append("<context>\n")
                chunks.forEachIndexed { index, chunk ->
                    val mem = memories.firstOrNull { it.id == chunk.fileId }
                    val sourceName = mem?.filename ?: "Document"
                    append("[${index + 1}] (Source: $sourceName)\n")
                    append(chunk.text)
                    append("\n\n")
                }
                append("</context>\n\n")
            }
            val notes = memories.filter { it.userNote.isNotBlank() }
            if (notes.isNotEmpty()) {
                append("<user_notes>\n")
                notes.forEach { mem ->
                    append("- ${mem.filename}: ${mem.userNote}\n")
                }
                append("</user_notes>\n\n")
            }
        }
        return buildString {
            append(systemPrompt)
            append("\n\n")
            if (contextBlock.isNotBlank()) {
                append(contextBlock)
            }
            append("Question: ")
            append(question)
        }
    }

    fun buildSources(chunks: List<Chunk>, memories: List<MemoryItem>): List<Source> {
        return chunks.mapNotNull { chunk ->
            val mem = memories.firstOrNull { it.id == chunk.fileId } ?: return@mapNotNull null
            Source(
                fileId = mem.id,
                filename = mem.filename,
                mimeType = mem.mimeType,
                snippet = chunk.text.take(200),
                score = 0f,
            )
        }.distinctBy { it.fileId }
    }
}
