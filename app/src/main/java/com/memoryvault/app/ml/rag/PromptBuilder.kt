package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.util.DateAnnotator
import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.Source
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PromptBuilder @Inject constructor() {

    private val dateAnnotator = DateAnnotator()

    // Kept short: every prompt token costs on-device prefill time.
    private val systemPrompt = """
        Answer the question using ONLY the context below, speaking to the user as "you".
        Dates in the context are followed by how far they are from today, for example "(tomorrow)" or "(3 days ago)". A due date that is already in the past means overdue.
        If the context does not mention what is asked, reply exactly: "I couldn't find this information in your stored memories."
        Write plain text only: no markdown, no asterisks, no em dashes.
    """.trimIndent()

    fun formatDate(millis: Long): String =
        SimpleDateFormat("d MMM yyyy", Locale.ENGLISH).format(Date(millis))

    private fun formatToday(millis: Long): String =
        SimpleDateFormat("EEEE, d MMMM yyyy", Locale.ENGLISH).format(Date(millis))

    /**
     * [dateNote] is an extra fact for the model, e.g. that nothing was saved on the date
     * the user asked about. [nowMillis] is injectable so tests are deterministic.
     */
    fun buildPrompt(
        question: String,
        chunks: List<Chunk>,
        memories: List<MemoryItem>,
        dateNote: String? = null,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val contextBlock = buildString {
            if (chunks.isNotEmpty()) {
                append("<context>\n")
                chunks.forEachIndexed { index, chunk ->
                    val mem = memories.firstOrNull { it.id == chunk.fileId }
                    val sourceName = mem?.filename ?: "Document"
                    val saved = mem?.let {
                        formatDate(if (it.capturedDate > 0) it.capturedDate else it.uploadDate)
                    }
                    append("[${index + 1}] (Source: $sourceName${if (saved != null) ", saved $saved" else ""})\n")
                    append(dateAnnotator.annotate(chunk.text, nowMillis))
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
            append("\nToday is ${formatToday(nowMillis)}. Each source shows the date it was saved.")
            if (dateNote != null) append("\n$dateNote")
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
