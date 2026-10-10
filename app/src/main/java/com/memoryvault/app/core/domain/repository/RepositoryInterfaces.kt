package com.memoryvault.app.core.domain.repository

import android.net.Uri

import com.memoryvault.app.core.domain.model.IndexedFolder
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.ModelInfo
import com.memoryvault.app.core.domain.model.ModelKind
import com.memoryvault.app.core.domain.model.SearchResult
import kotlinx.coroutines.flow.Flow

interface MemoryRepository {
    fun getAllMemories(): Flow<List<MemoryItem>>
    fun getRecentMemories(limit: Int): Flow<List<MemoryItem>>
    suspend fun getMemoryById(id: String): MemoryItem?
    fun observeMemoryById(id: String): Flow<MemoryItem?>
    suspend fun getMemoryBySourceUri(sourceUri: String): MemoryItem?
    suspend fun insertMemory(memory: MemoryItem): String
    suspend fun updateMemory(memory: MemoryItem)
    suspend fun deleteMemory(id: String)
    suspend fun deleteAllMemories()
    suspend fun searchMemories(query: String): List<SearchResult>
    fun getMemoryCount(): Flow<Int>
}

interface IndexedFolderRepository {
    fun getFolders(): Flow<List<IndexedFolder>>
    suspend fun getFoldersOnce(): List<IndexedFolder>
    suspend fun addFolder(folder: IndexedFolder)
    suspend fun removeFolder(uri: String)
    suspend fun markScanned(uri: String, timestamp: Long)
}



interface ModelRepository {
    fun getModels(): Flow<List<ModelInfo>>
    suspend fun getActiveModel(kind: ModelKind = ModelKind.LLM): ModelInfo?
    suspend fun setActiveModel(modelId: String, kind: ModelKind = ModelKind.LLM)
    suspend fun updateModel(model: ModelInfo)
    suspend fun getModelById(id: String): ModelInfo?
    fun getAvailableModels(): List<ModelInfo>
}

interface FileStorageRepository {
    suspend fun copyUriToInternal(uri: Uri, filename: String): String
    suspend fun readFile(path: String): ByteArray
    suspend fun deleteFile(path: String)
    suspend fun getStorageUsed(): Long
    fun getFilesDir(): String
}
