package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.text.WordTokenizer
import com.memoryvault.app.core.domain.model.Chunk

/**
 * When several saved items are the same kind of document (the gas bills of different months, the
 * same app's receipts), the newest one is the evidence for "what is the gas bill". Such items use
 * the same labels and differ in the amounts and dates, so they are recognised by the share of
 * words they have in common with the best match, not by any word list. Those items are put
 * newest first in the places they already hold; everything else stays where relevance put it.
 * The model reads the first source first, and the no-model fallback keeps the first of equals.
 */
object RecencyOrder {

    /** Share of its words an item must have in common with the best match to count as the same kind of document. */
    const val MIN_OVERLAP = 0.4

    /** [chunks] in relevance order; [savedAt] is the date each file was saved or captured, by file id. */
    fun newestFirst(chunks: List<Chunk>, savedAt: Map<String, Long>): List<Chunk> {
        if (chunks.size < 2) return chunks
        val anchor = chunks.first()
        val anchorWords = wordSet(anchor)
        val slots = chunks.indices.filter { index ->
            val chunk = chunks[index]
            chunk.fileId == anchor.fileId || overlap(anchorWords, wordSet(chunk)) >= MIN_OVERLAP
        }
        if (slots.size < 2) return chunks
        val sorted = slots.map { chunks[it] }.sortedByDescending { savedAt[it.fileId] ?: 0L }
        val result = chunks.toMutableList()
        slots.forEachIndexed { position, slot -> result[slot] = sorted[position] }
        return result
    }

    private fun wordSet(chunk: Chunk): Set<String> = WordTokenizer.words(chunk.text).map { it.text }.toSet()

    private fun overlap(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        return a.count { it in b }.toDouble() / minOf(a.size, b.size)
    }
}
