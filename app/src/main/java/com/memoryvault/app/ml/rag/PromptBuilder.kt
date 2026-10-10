package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.Source
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PromptBuilder @Inject constructor() {

    private val systemPrompt = """
        You are a strictly factual offline memory assistant.
        You must answer the user's question ONLY using the provided context blocks.
        CRITICAL RULE: If the provided context does not explicitly mention the specific subject or entities asked about in the question, you MUST reply exactly with: "I couldn't find this information in your stored memories."
        Do NOT guess, infer, or hallucinate. Do NOT provide partial answers about unrelated subjects.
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
