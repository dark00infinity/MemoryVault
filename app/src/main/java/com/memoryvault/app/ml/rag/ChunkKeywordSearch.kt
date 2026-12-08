package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.text.KeywordWeighting
import com.memoryvault.app.core.common.text.WeightedWord
import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.FtsQuery
import com.memoryvault.app.core.data.room.MemoryDao
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keyword side of retrieval. Which words matter is decided from the stored text itself
 * (see [KeywordWeighting]); chunks are ranked by the total weight of the words they contain.
 */
@Singleton
class ChunkKeywordSearch @Inject constructor(
    private val chunkDao: ChunkDao,
    private val memoryDao: MemoryDao,
) {

    /** [strong] is true when at least one rare, telling word of the question was found in the text. */
    data class Result(val chunks: List<ChunkEntity>, val keywords: List<WeightedWord>, val strong: Boolean = false)

    suspend fun search(
        words: List<String>,
        minShare: Double = MIN_SHARE_OF_BEST,
        ignoreCommonRule: Boolean = false,
    ): Result {
        // Recover closed compounds of tiny adjacent tokens dropped individually by length rules
        // ("to do" -> "todo", "wi fi" -> "wifi", "e mail" -> "email") without adding FTS noise.
        val compounds = words.zipWithNext { a, b ->
            val cleanA = a.lowercase()
            val cleanB = b.lowercase()
            val bothTinyLetters = cleanA.length in 1..2 && cleanB.length in 1..2
            val singlePrefix = cleanA.length == 1 && cleanB.length in 2..4
            if ((bothTinyLetters || singlePrefix) && cleanA.all(Char::isLetter) && cleanB.all(Char::isLetter)) {
                cleanA + cleanB
            } else {
                null
            }
        }.filterNotNull()
        // A word with nothing searchable in it (only punctuation) is dropped before it costs a query.
        val candidates = (words + compounds).distinct().filter { FtsQuery.term(it) != null }.take(MAX_QUESTION_WORDS)
        val total = chunkDao.getChunkCount()
        if (candidates.isEmpty() || total == 0) return Result(emptyList(), emptyList())

        val frequencies = LinkedHashMap<String, Int>()
        for (word in candidates) frequencies[word] = chunkDao.countMatching(FtsQuery.term(word)!!)
        val keywords = KeywordWeighting.select(frequencies, total, ignoreCommonRule = ignoreCommonRule)

        val scores = LinkedHashMap<String, Double>()
        val byId = HashMap<String, ChunkEntity>()
        val hasTellingHit = HashSet<String>()
        for (keyword in keywords) {
            val isTelling = KeywordWeighting.isTelling(keyword, total)
            for (chunk in chunkDao.findMatching(FtsQuery.term(keyword.word)!!, ROWS_PER_WORD)) {
                scores.merge(chunk.id, keyword.weight) { a, b -> a + b }
                byId[chunk.id] = chunk
                if (isTelling) hasTellingHit.add(chunk.id)
            }
        }
        // What the user called the item counts too: "which doctor" finds doctor_appointment.txt
        // even though its text only says "Dr".
        addLabelMatches(candidates, scores, byId)

        // A chunk that only shares a weak word with the question ("my") is not a keyword match;
        // keeping it would let it outrank the chunk that has the rare words. Any chunk matching a
        // telling word is kept even if another document matched an even rarer companion word.
        val best = scores.values.maxOrNull() ?: 0.0
        val ranked = scores.entries
            .filter { it.value >= best * minShare || it.key in hasTellingHit }
            .sortedByDescending { it.value }
            .mapNotNull { byId[it.key] }
        return Result(ranked, keywords, strong = keywords.any { KeywordWeighting.isTelling(it, total) })
    }

    private suspend fun addLabelMatches(
        candidates: List<String>,
        scores: MutableMap<String, Double>,
        byId: MutableMap<String, ChunkEntity>,
    ) {
        val items = memoryDao.countMemories()
        if (items == 0) return
        val matches = LinkedHashMap<String, List<String>>()
        for (word in candidates) {
            matches[word] = memoryDao.searchLabels(FtsQuery.term(word)!!)
        }
        for (label in KeywordWeighting.select(matches.mapValues { it.value.size }, items)) {
            for (memoryId in matches.getValue(label.word)) {
                for (chunk in chunkDao.getChunksForFile(memoryId)) {
                    scores.merge(chunk.id, label.weight) { a, b -> a + b }
                    byId[chunk.id] = chunk
                }
            }
        }
    }

    private companion object {
        const val MAX_QUESTION_WORDS = 16
        const val ROWS_PER_WORD = 300
        const val MIN_SHARE_OF_BEST = 0.5
    }
}
