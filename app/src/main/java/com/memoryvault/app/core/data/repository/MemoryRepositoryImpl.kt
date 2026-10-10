package com.memoryvault.app.core.data.repository

import androidx.room.withTransaction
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
        val keywordResults = memoryDao.searchMemories(query).map { it.toDomain() }
        val semanticResults = vectorStore.search(query, topK = 20)
        val semanticFileIds = semanticResults.map { it.fileId }.toSet()
        val semanticMemories = semanticFileIds.mapNotNull { memoryDao.getMemoryById(it)?.toDomain() }
        val seen = mutableSetOf<String>()
        val results = mutableListOf<SearchResult>()
        keywordResults.forEach { mem ->
            if (seen.add(mem.id)) {
                results.add(SearchResult(mem, score = 1.0f, matchedSnippet = findSnippet(mem, query)))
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

    override fun getMemoryCount(): Flow<Int> = memoryDao.getMemoryCount()

    private fun findSnippet(memory: MemoryItem, query: String): String {
        val fields = listOf(memory.userNote, memory.ocrText, memory.extractedText, memory.title)
        for (field in fields) {
            val idx = field.indexOf(query, ignoreCase = true)
            if (idx >= 0) {
                val start = (idx - 50).coerceAtLeast(0)
                val end = (idx + query.length + 50).coerceAtMost(field.length)
                return "…${field.substring(start, end)}…"
            }
        }
        return ""
    }
}
