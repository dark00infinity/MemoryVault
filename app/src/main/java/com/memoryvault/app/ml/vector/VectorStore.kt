package com.memoryvault.app.ml.vector

import android.util.Log
import com.memoryvault.app.BuildConfig
import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.ml.rag.EmbeddingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

data class VectorSearchResult(
    val chunkId: String,
    val fileId: String,
    val text: String,
    val score: Float,
)

/**
 * Persistent vector store: embeddings are saved in Room as float32 blobs (the source of truth,
 * which survives anything), and searched through an exact in-memory [FlatVectorIndex] that holds
 * them as one byte per dimension.
 *
 * The index is built on the first search, reading the saved vectors a few hundred at a time so
 * that loading 50,000 of them never needs more than a small slice of memory at once. Texts are
 * not kept in memory: only the few results of a search are looked up. Vectors of another length
 * (saved by an earlier embedding model) are skipped until they have been rebuilt.
 */
@Singleton
class VectorStore @Inject constructor(
    private val embeddingService: EmbeddingService,
    private val chunkDao: ChunkDao,
) {

    private val lock = Mutex()
    private var index: FlatVectorIndex? = null

    /**
     * Saves [embedding] for the chunk under the name of the model that made it ([model]; the model in
     * use unless told otherwise). A vector from another model, such as the stand-in used when the
     * embedder is unavailable, is saved but kept out of the index, and stays due for re-embedding.
     *
     * With [indexNow] false only the database is written. A caller that writes inside a database transaction must do
     * that and call [addToIndex] after the commit: the index lock is held for seconds while the index is built from
     * the database, and a write transaction must not wait for it.
     */
    suspend fun insert(
        chunkId: String,
        fileId: String,
        @Suppress("UNUSED_PARAMETER") text: String,
        embedding: FloatArray,
        model: String = embeddingService.modelId,
        indexNow: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        // Persist embedding to Room as a compact BLOB
        chunkDao.updateEmbedding(chunkId, floatArrayToBytes(embedding), model)
        if (indexNow) addToIndex(chunkId, fileId, embedding, model)
    }

    /**
     * Adds a vector that is already saved to the in-memory index. Never call this inside a database transaction (see
     * [insert]). A vector from another model than the one in use is left out.
     */
    suspend fun addToIndex(
        chunkId: String,
        fileId: String,
        embedding: FloatArray,
        model: String = embeddingService.modelId,
    ) = withContext(Dispatchers.IO) {
        if (model != embeddingService.modelId) return@withContext
        // An index that exists is kept up to date in place; one that does not is built on demand.
        lock.withLock {
            val current = index ?: return@withLock
            if (current.dimensions == embedding.size) current.add(chunkId, fileId, embedding) else index = null
        }
    }

    suspend fun search(query: String, topK: Int = 10): List<VectorSearchResult> = withContext(Dispatchers.IO) {
        val queryEmbedding = embeddingService.embedQuery(query)
        // The question could not be embedded: no dense ranking, and the index is left as it is.
        if (queryEmbedding.isEmpty()) return@withContext emptyList()
        val hits = lock.withLock { ensureIndex(queryEmbedding.size).search(queryEmbedding, topK) }
        if (hits.isEmpty()) return@withContext emptyList()
        val texts = chunkDao.getChunksByIds(hits.map { it.chunkId }).associate { it.id to it.text }
        // A vector whose chunk has been deleted in the meantime is not a result.
        hits.filter { it.chunkId in texts }.map { VectorSearchResult(it.chunkId, it.fileId, texts.getValue(it.chunkId), it.score) }
    }

    /**
     * Builds the index ahead of the first search, so that search does not pay for it (reading
     * 50,000 vectors takes about ten seconds on a phone). The length of a vector comes from
     * embedding one short text with the model in use. Does nothing if the index already exists.
     */
    suspend fun warmUp() = withContext(Dispatchers.IO) {
        if (lock.withLock { index } != null) return@withContext
        val dimensions = embeddingService.embedQuery(WARM_UP_TEXT).size
        if (dimensions == 0) return@withContext
        lock.withLock { ensureIndex(dimensions) }
        Unit
    }

    suspend fun deleteByFileId(fileId: String) = withContext(Dispatchers.IO) {
        // The embeddings in Room are deleted with the chunks; this only keeps the index in step.
        lock.withLock { index?.removeFile(fileId) }
    }

    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        lock.withLock { index = null }
    }

    /** Forgets the index so the next search rebuilds it from what is saved. */
    suspend fun invalidate() = deleteAll()

    suspend fun count(): Long = withContext(Dispatchers.IO) {
        lock.withLock { index?.size?.toLong() } ?: chunkDao.getChunksWithEmbeddingsCount(embeddingService.modelId).toLong()
    }

    /** The index for vectors of length [dimensions], built from the saved vectors when needed. Caller holds [lock]. */
    private suspend fun ensureIndex(dimensions: Int): FlatVectorIndex {
        index?.takeIf { it.dimensions == dimensions }?.let { return it }
        val model = embeddingService.modelId
        val built = FlatVectorIndex(dimensions, initialCapacity = chunkDao.getChunkCount().coerceAtLeast(1))
        var after = 0L
        while (true) {
            val rows = chunkDao.getEmbeddingRows(LOAD_PAGE, after, model)
            if (rows.isEmpty()) break
            for (row in rows) {
                if (row.embeddingBlob.size == dimensions * 4) built.add(row.id, row.fileId, bytesToFloatArray(row.embeddingBlob))
            }
            after = rows.last().rowId
        }
        built.recomputeCentre()
        index = built
        if (BuildConfig.DEBUG) logCensus(built.size)
        return built
    }

    /**
     * Debug builds only: which models the saved vectors come from. Chunks left under the hash stand-in or an older
     * model are not in the index, which would otherwise be invisible (see EmbedderTruncationTest).
     */
    private suspend fun logCensus(indexed: Int) {
        runCatching {
            val census = chunkDao.modelCensus().joinToString { "${it.model.ifEmpty { "none" }}=${it.chunks}" }
            Log.i("VectorStore", "index built with $indexed vectors; chunks by embedding model: $census")
        }
    }

    private fun floatArrayToBytes(arr: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(arr.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        arr.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    private fun bytesToFloatArray(bytes: ByteArray): FloatArray {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buffer.float }
    }

    companion object {
        /** Rows read from the database at a time while the index is built; a database cursor window holds about 2 MB. */
        private const val LOAD_PAGE = 300
        private const val WARM_UP_TEXT = "warm up"

        /** Below this many vectors an average says little, so vectors are compared as they are. */
        const val MIN_VECTORS_FOR_CENTERING = FlatVectorIndex.MIN_VECTORS_FOR_CENTERING
    }
}
