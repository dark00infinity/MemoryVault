package com.memoryvault.app.core.data.repository

import androidx.room.withTransaction
import com.memoryvault.app.core.common.util.KeywordExtractor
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
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val keywordResults = keywordMatches(trimmed)
        val semanticResults = vectorStore.search(trimmed, topK = 20)
        val semanticFileIds = semanticResults.map { it.fileId }.distinct()
        val semanticMemories = semanticFileIds.mapNotNull { memoryDao.getMemoryById(it)?.toDomain() }
        val seen = mutableSetOf<String>()
        val results = mutableListOf<SearchResult>()
        keywordResults.forEach { mem ->
            if (seen.add(mem.id)) {
                results.add(SearchResult(mem, score = 1.0f, matchedSnippet = findSnippet(mem, trimmed)))
            }
        }
        semanticMemories.forEach { mem ->
            if (seen.add(mem.id)) {
                val hit = semanticResults.firstOrNull { it.fileId == mem.id }
                results.add(SearchResult(mem, score = hit?.score ?: 0.5f, matchedSnippet = hit?.text ?: ""))
            }
        }
        results
    }

    /** Memories containing the query's keywords (or the whole query), best match first. */
    private suspend fun keywordMatches(query: String): List<MemoryItem> {
        val terms = (listOf(query) + KeywordExtractor.extract(query)).distinct()
        val hits = LinkedHashMap<String, Int>()
        val byId = HashMap<String, MemoryItem>()
        for (term in terms) {
            for (entity in memoryDao.searchMemories(term)) {
                hits.merge(entity.id, 1, Int::plus)
                if (entity.id !in byId) byId[entity.id] = entity.toDomain()
            }
        }
        return hits.entries.sortedByDescending { it.value }.mapNotNull { byId[it.key] }
    }

    override fun getMemoryCount(): Flow<Int> = memoryDao.getMemoryCount()

    private fun findSnippet(memory: MemoryItem, query: String): String {
        val fields = listOf(memory.userNote, memory.ocrText, memory.extractedText, memory.title)
        val needles = listOf(query) + KeywordExtractor.extract(query)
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
