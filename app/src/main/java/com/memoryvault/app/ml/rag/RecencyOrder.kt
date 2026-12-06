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

    /** Share of its content words an item must have in common with the best match to count as the same kind of document. */
    const val MIN_OVERLAP = 0.35

    /**
     * [chunks] in relevance order; [savedAt] is the date each file was saved or captured, by file id.
     * When [queryTerms] is supplied, a newer overlapping item (e.g. a different car listing in the same
     * app template) is only placed ahead of the top match if it also contains the query terms present
     * in the top match.
     */
    fun newestFirst(
        chunks: List<Chunk>,
        savedAt: Map<String, Long>,
        queryTerms: Collection<String> = emptyList(),
    ): List<Chunk> {
        if (chunks.size < 2) return chunks
        val anchor = chunks.first()
        val anchorWords = wordSet(anchor)
        val required = if (queryTerms.isEmpty()) emptySet() else {
            queryTerms.asSequence()
                .map { it.lowercase() }
                .filter { it.length >= 3 && it in anchorWords }
                .toSet()
        }
        val slots = chunks.indices.filter { index ->
            val chunk = chunks[index]
            if (chunk.fileId == anchor.fileId) {
                true
            } else {
                val words = wordSet(chunk)
                overlap(anchorWords, words) >= MIN_OVERLAP && required.all { it in words }
            }
        }
        if (slots.size < 2) return chunks
        val sorted = slots.map { chunks[it] }.sortedWith(
            compareByDescending<Chunk> { savedAt[it.fileId] ?: 0L }.thenBy { it.chunkIndex },
        )
        val result = chunks.toMutableList()
        slots.forEachIndexed { position, slot -> result[slot] = sorted[position] }
        return result
    }

    /**
     * Reorders [chunks] purely by [savedAt] when the user explicitly asked for the latest or earliest item,
     * preserving original chunk order within each item.
     */
    fun byTemporalOrder(
        chunks: List<Chunk>,
        savedAt: Map<String, Long>,
        oldestFirst: Boolean,
    ): List<Chunk> {
        if (chunks.size < 2) return chunks
        return if (oldestFirst) {
            chunks.sortedWith(compareBy<Chunk> { savedAt[it.fileId] ?: Long.MAX_VALUE }.thenBy { it.chunkIndex })
        } else {
            chunks.sortedWith(compareByDescending<Chunk> { savedAt[it.fileId] ?: 0L }.thenBy { it.chunkIndex })
        }
    }

    private fun wordSet(chunk: Chunk): Set<String> = WordTokenizer.words(chunk.text)
        .asSequence()
        .map { it.text }
        .filter { it.length >= 3 && it.any(Char::isLetter) }
        .toSet()

    private fun overlap(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        return a.count { it in b }.toDouble() / minOf(a.size, b.size)
    }
}
