package com.memoryvault.app.core.data.room

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories ORDER BY uploadDate DESC")
    fun getAllMemories(): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories WHERE capturedDate >= :start AND capturedDate < :end ORDER BY capturedDate DESC LIMIT :limit")
    suspend fun getMemoriesCapturedBetween(start: Long, end: Long, limit: Int): List<MemoryEntity>

    @Query("SELECT * FROM memories ORDER BY uploadDate DESC LIMIT :limit")
    fun getRecentMemories(limit: Int): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories WHERE id = :id")
    suspend fun getMemoryById(id: String): MemoryEntity?

    @Query("SELECT * FROM memories WHERE id = :id")
    fun observeMemoryById(id: String): Flow<MemoryEntity?>

    @Query("SELECT * FROM memories WHERE sourceUri = :sourceUri LIMIT 1")
    suspend fun getMemoryBySourceUri(sourceUri: String): MemoryEntity?

    @Query("SELECT COUNT(*) FROM memories")
    fun getMemoryCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(memory: MemoryEntity)

    @Update
    suspend fun updateMemory(memory: MemoryEntity)

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun deleteMemory(id: String)

    @Query("DELETE FROM memories")
    suspend fun deleteAllMemories()

    @Query("SELECT * FROM memories WHERE title LIKE '%' || :query || '%' OR userNote LIKE '%' || :query || '%' OR ocrText LIKE '%' || :query || '%' OR extractedText LIKE '%' || :query || '%' OR filename LIKE '%' || :query || '%' OR tags LIKE '%' || :query || '%' ORDER BY uploadDate DESC")
    suspend fun searchMemories(query: String): List<MemoryEntity>
}

@Dao
interface ChunkDao {
    @Query("SELECT * FROM chunks WHERE fileId = :fileId ORDER BY chunkIndex")
    suspend fun getChunksForFile(fileId: String): List<ChunkEntity>

    @Query("SELECT * FROM chunks WHERE id IN (:ids)")
    suspend fun getChunksByIds(ids: List<String>): List<ChunkEntity>

    @Query("SELECT COUNT(*) FROM chunks")
    suspend fun getChunkCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunks(chunks: List<ChunkEntity>)

    @Query("DELETE FROM chunks WHERE fileId = :fileId")
    suspend fun deleteChunksForFile(fileId: String)

    @Query("DELETE FROM chunks")
    suspend fun deleteAllChunks()

    @Query("SELECT * FROM chunks WHERE text LIKE '%' || :query || '%'")
    suspend fun searchChunks(query: String): List<ChunkEntity>

    @Query("SELECT COUNT(*) FROM chunks WHERE embeddingBlob IS NULL")
    suspend fun countUnembedded(): Int

    @Query("SELECT * FROM chunks WHERE embeddingBlob IS NOT NULL")
    suspend fun getChunksWithEmbeddings(): List<ChunkEntity>

    @Query("UPDATE chunks SET embeddingBlob = :embeddingBlob WHERE id = :chunkId")
    suspend fun updateEmbedding(chunkId: String, embeddingBlob: ByteArray)
}




@Dao
interface ModelDao {
    @Query("SELECT * FROM models")
    fun getModels(): Flow<List<ModelEntity>>

    @Query("SELECT * FROM models WHERE isActive = 1 AND kind = :kind LIMIT 1")
    suspend fun getActiveModel(kind: String): ModelEntity?

    @Query("SELECT * FROM models WHERE id = :id")
    suspend fun getModelById(id: String): ModelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertModel(model: ModelEntity)

    @Update
    suspend fun updateModel(model: ModelEntity)

    @Query("UPDATE models SET isActive = (id = :modelId) WHERE kind = :kind")
    suspend fun setActiveModel(modelId: String, kind: String)

    @Query("DELETE FROM models WHERE id = :id")
    suspend fun deleteModel(id: String)
}

@Dao
interface IndexedFolderDao {
    @Query("SELECT * FROM indexed_folders ORDER BY addedDate DESC")
    fun getAllFolders(): Flow<List<IndexedFolderEntity>>

    @Query("SELECT * FROM indexed_folders")
    suspend fun getAllFoldersOnce(): List<IndexedFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolder(folder: IndexedFolderEntity)

    @Query("DELETE FROM indexed_folders WHERE uri = :uri")
    suspend fun deleteFolder(uri: String)

    @Query("UPDATE indexed_folders SET lastScanDate = :timestamp WHERE uri = :uri")
    suspend fun updateLastScanDate(uri: String, timestamp: Long)
}
