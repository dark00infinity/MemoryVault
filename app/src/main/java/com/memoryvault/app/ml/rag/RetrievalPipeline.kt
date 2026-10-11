package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.util.DateIntent
import com.memoryvault.app.core.common.util.KeywordExtractor
import com.memoryvault.app.core.common.util.RelativeDateParser
import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.MemoryDao
import com.memoryvault.app.core.data.room.toDomain
import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.RetrievalResult
import com.memoryvault.app.ml.vector.VectorStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hybrid retrieval:
 * 1. Semantic search over chunk embeddings
 * 2. Keyword search for the question's content words
 * 3. Reciprocal Rank Fusion of the two rankings
 * 4. If the question names a date ("yesterday", "12 oct"), load what was saved then directly
 * 5. Pick a bounded, de-duplicated context and build the prompt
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
        val dense = vectorStore.search(question, topK = DENSE_CANDIDATES)
        val keywordHits = keywordSearch(question)

        val chunkFileIds = HashMap<String, String>()
        dense.forEach { chunkFileIds[it.chunkId] = it.fileId }
        keywordHits.forEach { chunkFileIds[it.id] = it.fileId }

        val dateRange = relativeDateParser.parse(question)
        // Everything captured inside the asked-for period, found directly rather than
        // through similarity, so "what did I upload on 12 Oct" lists those items.
        val inRangeMemories = dateRange?.let {
            memoryDao.getMemoriesCapturedBetween(it.first, it.last + 1, DATE_MODE_MEMORIES)
        }.orEmpty()
        // "What did I upload yesterday" restricts to that day. "Is my bill due today" only
        // mentions a date, so items from any day stay eligible and that day merely gets a boost.
        val savedDateQuestion = dateRange != null && DateIntent.asksWhenSaved(question)
        val dateMode = savedDateQuestion && inRangeMemories.isNotEmpty()
        val inRangeIds = inRangeMemories.map { it.id }.toSet()
        val inRangeChunks = inRangeMemories
            .flatMap { chunkDao.getChunksForFile(it.id) }
            .associate { it.id to it.toDomain() }
        val inRangeChunkIds = inRangeChunks.keys

        val fused = RankFusion.fuse(
            rankings = listOf(dense.map { it.chunkId }, keywordHits.map { it.id }) +
                // Lets items from the mentioned day surface even when nothing else matched them.
                if (!dateMode && inRangeChunkIds.isNotEmpty()) listOf(inRangeChunkIds.toList()) else emptyList(),
            boostedIds = chunkFileIds.filterValues { it in inRangeIds }.keys + inRangeChunkIds,
        )

        // Prompt processing dominates answer latency, so cap both the chunk count and the
        // total characters, and drop chunks whose text is already in the prompt.
        val rankedIds: List<String>
        val candidates: Map<String, Chunk>
        if (dateMode) {
            // Only items from that period, best match first, then any remaining chunks.
            val byScore = fused.map { it.first }.filter { it in inRangeChunks }
            val scored = byScore.toSet()
            rankedIds = byScore + inRangeChunks.keys.filter { it !in scored }
            candidates = inRangeChunks
        } else {
            rankedIds = fused.map { it.first }
            val fromDatabase = chunkDao.getChunksByIds(rankedIds.take(FINAL_TOP_N * 2).filter { it !in inRangeChunks })
                .associate { it.id to it.toDomain() }
            candidates = fromDatabase + inRangeChunks
        }
        val chunks = ContextSelector.select(
            rankedIds = rankedIds,
            candidates = candidates,
            maxChunks = FINAL_TOP_N,
            charBudget = CONTEXT_CHAR_BUDGET,
            // In date mode keep one or two chunks per item so every item from that day shows up.
            perFileCap = if (dateMode) 2 else null,
        )

        // A date was asked for but nothing was captured then: say so instead of guessing.
        val dateNote = when {
            // The model tends to name just one item, so state the full list outright.
            dateMode -> "Items saved in the period you asked about: " +
                inRangeMemories.joinToString(", ") { it.filename } + "."
            savedDateQuestion ->
                "Nothing was saved on ${promptBuilder.formatDate(dateRange!!.first)}" +
                    if (dateRange.last - dateRange.first > DAY_MILLIS) " (or that period)." else "."
            else -> null
        }

        val fileIds = chunks.map { it.fileId }.distinct()
        val memories = fileIds.mapNotNull { memoryDao.getMemoryById(it)?.toDomain() }

        RetrievalResult(
            chunks = chunks,
            sources = promptBuilder.buildSources(chunks, memories),
            augmentedPrompt = promptBuilder.buildPrompt(question, chunks, memories, dateNote),
        )
    }

    fun buildPrompt(question: String, chunks: List<Chunk>, memories: List<MemoryItem>): String {
        return promptBuilder.buildPrompt(question, chunks, memories)
    }

    /** Chunks containing the question's keywords, those matching the most keywords first. */
    private suspend fun keywordSearch(question: String): List<ChunkEntity> {
        val keywords = KeywordExtractor.extract(question)
        if (keywords.isEmpty()) return emptyList()
        val hits = LinkedHashMap<String, Int>()
        val byId = HashMap<String, ChunkEntity>()
        for (keyword in keywords) {
            for (chunk in chunkDao.searchChunks(keyword)) {
                hits.merge(chunk.id, 1, Int::plus)
                byId[chunk.id] = chunk
            }
        }
        return hits.entries.sortedByDescending { it.value }.mapNotNull { byId[it.key] }
    }

    companion object {
        private const val DENSE_CANDIDATES = 20
        private const val FINAL_TOP_N = 5
        private const val DATE_MODE_MEMORIES = 10
        private const val DAY_MILLIS = 24L * 60 * 60 * 1000
        private const val CONTEXT_CHAR_BUDGET = 4000
    }
}
