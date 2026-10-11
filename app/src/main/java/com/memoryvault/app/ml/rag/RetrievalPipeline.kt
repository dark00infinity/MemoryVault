package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.util.RelativeDateParser
import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.MemoryDao
import com.memoryvault.app.core.data.room.toDomain
import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.RetrievalResult
import com.memoryvault.app.core.domain.model.Source
import com.memoryvault.app.ml.vector.VectorStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hybrid retrieval pipeline adapted from the ToolNeuron reference:
 * 1. Generate query embedding
 * 2. Semantic search (ObjectBox vector) → top-K chunks
 * 3. Keyword/metadata search (Room LIKE query)
 * 4. Merge + RRF ranking (Reciprocal Rank Fusion, k=60), with a recency boost
 *    when the question contains a relative-date phrase ("last week", ...)
 * 5. Retrieve attached notes + metadata
 * 6. Build augmented prompt
 */
@Singleton
class RetrievalPipeline @Inject constructor(
    private val vectorStore: VectorStore,
    private val memoryDao: MemoryDao,
    private val chunkDao: ChunkDao,
    private val promptBuilder: PromptBuilder,
    private val relativeDateParser: RelativeDateParser,
) {

    suspend fun retrieve(question: String): RetrievalResult = withContext(Dispatchers.Default) {
        // No LLM query expansion: it cost a full model pass before every answer, and the
        // hybrid vector + keyword search already covers paraphrases.
        val denseRanking = vectorStore.search(question, topK = DENSE_CANDIDATES)
            .map { it.chunkId to it }
        val keywordRanking = chunkDao.searchChunks(question).map { it.id to it }

        val chunkFileIds = HashMap<String, String>()
        denseRanking.forEach { (id, r) -> chunkFileIds[id] = r.fileId }
        keywordRanking.forEach { (id, e) -> chunkFileIds[id] = e.fileId }

        val dateRange = relativeDateParser.parse(question)
        val dateBoostFileIds: Set<String> = if (dateRange != null) {
            chunkFileIds.values.distinct()
                .mapNotNull { fileId -> memoryDao.getMemoryById(fileId) }
                .filter { it.capturedDate in dateRange }
                .map { it.id }
                .toSet()
        } else {
            emptySet()
        }

        val fused = rrfFuse(denseRanking, keywordRanking, chunkFileIds, dateBoostFileIds)

        // Prompt processing dominates answer latency, so cap both the chunk count and the
        // total characters, and drop chunks whose text is already in the prompt.
        val candidates = chunkDao.getChunksByIds(fused.take(FINAL_TOP_N * 2).map { it.first })
            .associateBy { it.id }
        val chunks = ArrayList<Chunk>()
        val seenTexts = HashSet<String>()
        var budget = CONTEXT_CHAR_BUDGET
        for ((chunkId, _) in fused) {
            if (chunks.size >= FINAL_TOP_N) break
            val entity = candidates[chunkId] ?: continue
            if (!seenTexts.add(entity.text.trim())) continue
            if (chunks.isNotEmpty() && entity.text.length > budget) continue
            budget -= entity.text.length
            chunks.add(entity.toDomain())
        }

        val fileIds = chunks.map { it.fileId }.distinct()
        val memories = fileIds.mapNotNull { memoryDao.getMemoryById(it)?.toDomain() }

        val sources = promptBuilder.buildSources(chunks, memories)
        val prompt = promptBuilder.buildPrompt(question, chunks, memories)

        RetrievalResult(
            chunks = chunks,
            sources = sources,
            augmentedPrompt = prompt,
        )
    }

    fun buildPrompt(question: String, chunks: List<Chunk>, memories: List<MemoryItem>): String {
        return promptBuilder.buildPrompt(question, chunks, memories)
    }

    private data class RankedItem(val chunkId: String, val rank: Int)

    private fun rrfFuse(
        dense: List<Pair<String, com.memoryvault.app.ml.vector.VectorSearchResult>>,
        keyword: List<Pair<String, com.memoryvault.app.core.data.room.ChunkEntity>>,
        chunkFileIds: Map<String, String>,
        dateBoostFileIds: Set<String>,
    ): List<Pair<String, Int>> {
        val scores = HashMap<String, Double>()
        dense.forEachIndexed { idx, (chunkId, _) ->
            scores.merge(chunkId, 1.0 / (RRF_K + idx + 1)) { a, b -> a + b }
        }
        keyword.forEachIndexed { idx, (chunkId, _) ->
            scores.merge(chunkId, 1.0 / (RRF_K + idx + 1)) { a, b -> a + b }
        }
        if (dateBoostFileIds.isNotEmpty()) {
            for (chunkId in scores.keys.toList()) {
                val fileId = chunkFileIds[chunkId]
                if (fileId != null && fileId in dateBoostFileIds) {
                    scores[chunkId] = scores.getValue(chunkId) + DATE_BOOST
                }
            }
        }
        return scores.entries
            .sortedByDescending { it.value }
            .map { it.key to it.value.toInt() }
    }

    companion object {
        private const val DENSE_CANDIDATES = 20
        private const val FINAL_TOP_N = 5
        private const val CONTEXT_CHAR_BUDGET = 4000
        private const val RRF_K = 60
        private const val DATE_BOOST = 1.0 / RRF_K
    }
}
