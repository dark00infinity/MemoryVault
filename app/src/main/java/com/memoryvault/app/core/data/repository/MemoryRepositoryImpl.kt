package com.memoryvault.app.core.data.repository

import androidx.room.withTransaction
import com.memoryvault.app.core.common.text.KeywordWeighting
import com.memoryvault.app.core.common.text.WordTokenizer
import com.memoryvault.app.core.data.room.FtsQuery
import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.MemoryDao
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.core.data.room.toDomain
import com.memoryvault.app.core.data.room.toEntity
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.SearchResult
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.MemoryRepository
import com.memoryvault.app.ml.vector.VectorStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MemoryRepositoryImpl @Inject constructor(
    private val database: MemoryVaultDatabase,
    private val memoryDao: MemoryDao,
    private val chunkDao: ChunkDao,
    private val vectorStore: VectorStore,
    private val fileStorageRepository: FileStorageRepository,
) : MemoryRepository {

    override fun getAllMemories(): Flow<List<MemoryItem>> =
        memoryDao.getAllMemories().map { list -> list.map { it.toDomain() } }

    override fun getRecentMemories(limit: Int): Flow<List<MemoryItem>> =
        memoryDao.getRecentMemories(limit).map { list -> list.map { it.toDomain() } }

    override suspend fun getMemoryById(id: String): MemoryItem? = withContext(Dispatchers.IO) {
        memoryDao.getMemoryById(id)?.toDomain()
    }

    override fun observeMemoryById(id: String): Flow<MemoryItem?> =
        memoryDao.observeMemoryById(id).map { it?.toDomain() }

    override suspend fun getMemoryBySourceUri(sourceUri: String): MemoryItem? = withContext(Dispatchers.IO) {
        if (sourceUri.isBlank()) return@withContext null
        memoryDao.getMemoryBySourceUri(sourceUri)?.toDomain()
    }

    override suspend fun insertMemory(memory: MemoryItem): String = withContext(Dispatchers.IO) {
        memoryDao.insertMemory(memory.toEntity())
        memory.id
    }

    override suspend fun updateMemory(memory: MemoryItem) = withContext(Dispatchers.IO) {
        memoryDao.updateMemory(memory.copy(modifiedDate = System.currentTimeMillis()).toEntity())
    }

    override suspend fun deleteMemory(id: String) = withContext(Dispatchers.IO) {
        val memory = memoryDao.getMemoryById(id)?.toDomain()
        // Chunks + the memory row must disappear together — a crash between the two
        // used to leave an orphaned memory row pointing at deleted chunks.
        database.withTransaction {
            chunkDao.deleteChunksForFile(id)
            memoryDao.deleteMemory(id)
        }
        vectorStore.deleteByFileId(id)
        if (memory?.localPath?.isNotBlank() == true) {
            fileStorageRepository.deleteFile(memory.localPath)
        }
    }

    override suspend fun deleteAllMemories() = withContext(Dispatchers.IO) {
        val memories = memoryDao.getAllMemories().first().map { it.toDomain() }
        database.withTransaction {
            chunkDao.deleteAllChunks()
            memoryDao.deleteAllMemories()
        }
        vectorStore.deleteAll()
        memories.forEach { memory ->
            if (memory.localPath.isNotBlank()) {
                fileStorageRepository.deleteFile(memory.localPath)
            }
        }
    }

    override suspend fun searchMemories(query: String): List<SearchResult> = withContext(Dispatchers.IO) {
        val trimmed = com.memoryvault.app.ml.rag.QueryNormalizer.normalize(query)
        if (trimmed.isEmpty()) return@withContext emptyList()
        val keywordScores = keywordMatchScores(trimmed)
        val semanticResults = vectorStore.search(trimmed, topK = 20)
        val semanticByFile = LinkedHashMap<String, com.memoryvault.app.ml.vector.VectorSearchResult>()
        for (hit in semanticResults) semanticByFile.putIfAbsent(hit.fileId, hit)

        val keywordIds = keywordScores.keys.take(MAX_KEYWORD_RESULTS).toList()
        val semanticIds = semanticByFile.keys.toList()
        val fused = com.memoryvault.app.ml.rag.RankFusion.fuse(
            listOf(keywordIds, semanticIds).filter { it.isNotEmpty() },
        )
        val candidateIds = fused.take(MAX_KEYWORD_RESULTS).map { it.first }
        if (candidateIds.isEmpty()) return@withContext emptyList()
        val byId = memoryDao.getMemoriesByIds(candidateIds).associateBy { it.id }

        val maxRrf = fused.firstOrNull()?.second ?: 1.0
        val temporal = com.memoryvault.app.ml.rag.TemporalIntent.detect(WordTokenizer.words(trimmed))
        val results = fused.mapNotNull { (id, rrf) ->
            val mem = byId[id]?.toDomain() ?: return@mapNotNull null
            val semantic = semanticByFile[id]
            val snippet = when {
                id in keywordScores -> findSnippet(mem, trimmed).ifEmpty { semantic?.text.orEmpty() }
                else -> semantic?.text.orEmpty()
            }
            SearchResult(mem, score = (rrf / maxRrf).toFloat().coerceIn(0f, 1f), matchedSnippet = snippet)
        }
        when (temporal.order) {
            com.memoryvault.app.ml.rag.TemporalIntent.Order.LATEST ->
                results.sortedByDescending { if (it.memoryItem.capturedDate > 0) it.memoryItem.capturedDate else it.memoryItem.uploadDate }
            com.memoryvault.app.ml.rag.TemporalIntent.Order.EARLIEST ->
                results.sortedBy { if (it.memoryItem.capturedDate > 0) it.memoryItem.capturedDate else it.memoryItem.uploadDate }
            com.memoryvault.app.ml.rag.TemporalIntent.Order.NONE -> results
        }
    }

    /**
     * Memories containing the query as typed or its informative words, ranked by total keyword weight and newest-first on ties.
     */
    private suspend fun keywordMatchScores(query: String): Map<String, Double> {
        val words = WordTokenizer.words(query).map { it.text }.distinct().filter { FtsQuery.term(it) != null }.take(MAX_QUERY_WORDS)
        val total = memoryDao.countMemories()
        val matchesByWord = LinkedHashMap<String, List<String>>()
        for (word in words) {
            // Ids only: a common word matches most of the vault, and each item carries its whole text.
            matchesByWord[word] = memoryDao.searchMemoryIds(FtsQuery.term(word)!!)
        }
        val keywords = KeywordWeighting.select(matchesByWord.mapValues { it.value.size }, total)

        val scores = LinkedHashMap<String, Double>()
        for (keyword in keywords) {
            for (id in matchesByWord.getValue(keyword.word)) scores.merge(id, keyword.weight) { a, b -> a + b }
        }
        // The query exactly as typed counts too, so a phrase beats scattered single words.
        val phrase = FtsQuery.phrase(query)
        if (words.size > 1 && phrase != null) {
            val phraseBonus = keywords.maxOfOrNull { it.weight } ?: 1.0
            for (id in memoryDao.searchMemoryIds(phrase)) scores.merge(id, phraseBonus) { a, b -> a + b }
        }
        return scores.entries
            .sortedByDescending { it.value }
            .associate { it.key to it.value }
    }

    override fun getMemoryCount(): Flow<Int> = memoryDao.getMemoryCount()

    private companion object {
        const val MAX_QUERY_WORDS = 16

        /** The most keyword matches one search shows, the best first. */
        const val MAX_KEYWORD_RESULTS = 100
    }

    private fun findSnippet(memory: MemoryItem, query: String): String {
        val fields = listOf(memory.userNote, memory.ocrText, memory.extractedText, memory.title)
        val needles = listOf(query) + WordTokenizer.words(query).map { it.text }.distinct()
        for (needle in needles) {
            for (field in fields) {
                val idx = field.indexOf(needle, ignoreCase = true)
                if (idx >= 0) {
                    val start = (idx - 50).coerceAtLeast(0)
                    val end = (idx + needle.length + 50).coerceAtMost(field.length)
                    return "…${field.substring(start, end)}…"
                }
            }
        }
        return ""
    }
}
