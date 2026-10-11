package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.text.KeywordWeighting
import com.memoryvault.app.core.common.text.WeightedWord
import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.LikePattern
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keyword side of retrieval. Which words matter is decided from the stored text itself
 * (see [KeywordWeighting]); chunks are ranked by the total weight of the words they contain.
 */
@Singleton
class ChunkKeywordSearch @Inject constructor(
    private val chunkDao: ChunkDao,
) {

    data class Result(val chunks: List<ChunkEntity>, val keywords: List<WeightedWord>)

    suspend fun search(words: List<String>): Result {
        val candidates = words.distinct().take(MAX_QUESTION_WORDS)
        val total = chunkDao.getChunkCount()
        if (candidates.isEmpty() || total == 0) return Result(emptyList(), emptyList())

        val frequencies = LinkedHashMap<String, Int>()
        for (word in candidates) frequencies[word] = chunkDao.countMatching(LikePattern.contains(word))
        val keywords = KeywordWeighting.select(frequencies, total)

        val scores = LinkedHashMap<String, Double>()
        val byId = HashMap<String, ChunkEntity>()
        for (keyword in keywords) {
            for (chunk in chunkDao.findMatching(LikePattern.contains(keyword.word), ROWS_PER_WORD)) {
                scores.merge(chunk.id, keyword.weight) { a, b -> a + b }
                byId[chunk.id] = chunk
            }
        }
        val ranked = scores.entries.sortedByDescending { it.value }.mapNotNull { byId[it.key] }
        return Result(ranked, keywords)
    }

    private companion object {
        const val MAX_QUESTION_WORDS = 16
        const val ROWS_PER_WORD = 300
    }
}
