package com.memoryvault.app.ml.vector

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
 * Persistent vector store backed by Room.
 * Embeddings are stored as raw float32 BLOBs (not text) to keep the DB small and
 * avoid per-load string parsing. On first search, all embeddings are loaded into
 * an in-memory cache, each paired with a binary hash code (RandomProjection) so
 * the bulk of the corpus can be ranked by cheap Hamming distance (XOR + popcount)
 * before the small survivor set is re-ranked with exact cosine similarity.
 * The cache is rebuilt if the store is modified.
 */
@Singleton
class VectorStore @Inject constructor(
    private val embeddingService: EmbeddingService,
    private val chunkDao: ChunkDao,
    private val randomProjection: RandomProjection,
) {

    private val cacheMutex = Mutex()
    @Volatile
    private var cache: List<CachedVector>? = null

    private data class CachedVector(
        val chunkId: String,
        val fileId: String,
        val text: String,
        val embedding: FloatArray,
        val binaryCode: LongArray,
    )

    suspend fun insert(chunkId: String, fileId: String, text: String, embedding: FloatArray) = withContext(Dispatchers.IO) {
        // Persist embedding to Room as a compact BLOB
        chunkDao.updateEmbedding(chunkId, floatArrayToBytes(embedding))
        // Patch the cache in place (O(1) — one binary-code projection) instead of
        // nulling it: nulling here would force the next search to rebuild binary
        // codes for the ENTIRE corpus, turning a single-chunk update into an
        // O(corpus) stall for whichever search happens to land next.
        val updated = CachedVector(
            chunkId = chunkId,
            fileId = fileId,
            text = text,
            embedding = embedding,
            binaryCode = randomProjection.project(embedding),
        )
        cacheMutex.withLock {
            cache = cache?.let { current -> current.filterNot { it.chunkId == chunkId } + updated }
        }
    }

    suspend fun search(query: String, topK: Int = 10): List<VectorSearchResult> = withContext(Dispatchers.IO) {
        val queryEmbedding = embeddingService.embed(query)
        val all = ensureCacheLoaded()
        if (all.isEmpty()) return@withContext emptyList()

        // Stage 1: cheap Hamming-distance prefilter (integer popcount, no floats)
        // narrows the whole corpus down to a small shortlist.
        val queryCode = randomProjection.project(queryEmbedding)
        val shortlistSize = (topK * PREFILTER_MULTIPLIER).coerceAtLeast(MIN_CANDIDATES).coerceAtMost(all.size)
        val shortlist = all
            .map { it to randomProjection.hammingDistance(it.binaryCode, queryCode) }
            .sortedBy { it.second }
            .take(shortlistSize)
            .map { it.first }

        // Stage 2: exact cosine re-rank, only over the shortlist.
        shortlist.map { vec ->
            VectorSearchResult(
                chunkId = vec.chunkId,
                fileId = vec.fileId,
                text = vec.text,
                score = cosineSimilarity(queryEmbedding, vec.embedding),
            )
        }.sortedByDescending { it.score }.take(topK)
    }

    suspend fun deleteByFileId(fileId: String) = withContext(Dispatchers.IO) {
        // Embeddings are deleted when chunks are deleted (via deleteChunksForFile)
        // Just invalidate the cache
        cacheMutex.withLock { cache = null }
    }

    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        cacheMutex.withLock { cache = null }
    }

    suspend fun count(): Long = withContext(Dispatchers.IO) {
        ensureCacheLoaded().size.toLong()
    }

    private suspend fun ensureCacheLoaded(): List<CachedVector> {
        cache?.let { return it }
        return cacheMutex.withLock {
            cache?.let { return it }
            val chunks = chunkDao.getChunksWithEmbeddings()
            val loaded = chunks.mapNotNull { entity ->
                val blob = entity.embeddingBlob ?: return@mapNotNull null
                val emb = bytesToFloatArray(blob)
                CachedVector(
                    chunkId = entity.id,
                    fileId = entity.fileId,
                    text = entity.text,
                    embedding = emb,
                    binaryCode = randomProjection.project(emb),
                )
            }
            cache = loaded
            loaded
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

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = Math.sqrt((normA * normB).toDouble()).toFloat()
        return if (denom > 0f) dot / denom else 0f
    }

    companion object {
        // Shortlist width relative to topK before exact re-ranking kicks in.
        private const val PREFILTER_MULTIPLIER = 5
        private const val MIN_CANDIDATES = 50
    }
}
