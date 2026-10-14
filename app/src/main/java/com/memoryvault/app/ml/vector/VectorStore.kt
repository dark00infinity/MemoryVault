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
 *
 * Embeddings are stored as raw float32 BLOBs (not text) to keep the DB small and avoid per-load
 * string parsing. On first search, all embeddings are loaded into an in-memory cache, each paired
 * with a binary hash code (RandomProjection) so the bulk of the corpus can be ranked by cheap
 * Hamming distance (XOR + popcount) before the small survivor set is re-ranked with exact cosine
 * similarity.
 *
 * Sentence embeddings share a large common component, which makes a few short, generic items
 * ("hubs") look close to almost every question. Once there are enough vectors, the average vector
 * of the collection is subtracted from every vector and from the query before comparing, which
 * removes that shared component and lets the item that is actually about the question win.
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

    /** The collection's average vector, or null while there are too few vectors to mean anything. */
    @Volatile
    private var centroid: FloatArray? = null

    /** How many vectors the centroid was computed from. */
    @Volatile
    private var centroidBasis = 0

    private class CachedVector(
        val chunkId: String,
        val fileId: String,
        val text: String,
        /** The vector as stored, kept so the centroid can be recomputed. */
        val raw: FloatArray,
        /** The vector as compared: centred and length one when a centroid exists, else [raw]. */
        val compared: FloatArray,
        val binaryCode: LongArray,
    )

    suspend fun insert(chunkId: String, fileId: String, text: String, embedding: FloatArray) = withContext(Dispatchers.IO) {
        // Persist embedding to Room as a compact BLOB
        chunkDao.updateEmbedding(chunkId, floatArrayToBytes(embedding))
        // Patch the cache in place (one binary-code projection) instead of nulling it: nulling
        // would force the next search to rebuild the codes of the ENTIRE collection.
        cacheMutex.withLock {
            val current = cache ?: return@withLock
            val compared = centred(embedding, centroid)
            val updated = CachedVector(chunkId, fileId, text, embedding, compared, randomProjection.project(compared))
            val next = current.filterNot { it.chunkId == chunkId } + updated
            cache = next
            // The average moves as the collection grows; refresh it when it has doubled, and
            // compute it for the first time once there is enough data.
            val needsFirstCentroid = centroid == null && next.size >= MIN_VECTORS_FOR_CENTERING
            val needsRefresh = centroid != null && next.size >= centroidBasis * 2
            if (needsFirstCentroid || needsRefresh) cache = null
        }
    }

    suspend fun search(query: String, topK: Int = 10): List<VectorSearchResult> = withContext(Dispatchers.IO) {
        val queryEmbedding = embeddingService.embedQuery(query)
        // Vectors from another embedding model (a different length) cannot be compared with this
        // question; they are skipped until they have been rebuilt.
        val all = ensureCacheLoaded().filter { it.raw.size == queryEmbedding.size }
        if (all.isEmpty()) return@withContext emptyList()

        val queryCompared = centred(queryEmbedding, centroid)

        // Stage 1: cheap Hamming-distance prefilter (integer popcount, no floats)
        // narrows the whole corpus down to a small shortlist.
        val queryCode = randomProjection.project(queryCompared)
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
                score = cosineSimilarity(queryCompared, vec.compared),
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
            val stored = chunkDao.getChunksWithEmbeddings().mapNotNull { entity ->
                val blob = entity.embeddingBlob ?: return@mapNotNull null
                entity to bytesToFloatArray(blob)
            }
            val center = averageOf(stored.map { it.second })
            centroid = center
            centroidBasis = stored.size
            val loaded = stored.map { (entity, raw) ->
                val compared = centred(raw, center)
                CachedVector(entity.id, entity.fileId, entity.text, raw, compared, randomProjection.project(compared))
            }
            cache = loaded
            loaded
        }
    }

    /** The mean of [vectors] of the most common length, or null when there are too few to be meaningful. */
    private fun averageOf(vectors: List<FloatArray>): FloatArray? {
        if (vectors.size < MIN_VECTORS_FOR_CENTERING) return null
        val size = vectors.groupingBy { it.size }.eachCount().maxByOrNull { it.value }?.key ?: return null
        val same = vectors.filter { it.size == size }
        if (same.size < MIN_VECTORS_FOR_CENTERING) return null
        val mean = FloatArray(size)
        for (v in same) for (i in 0 until size) mean[i] += v[i]
        for (i in 0 until size) mean[i] /= same.size
        return mean
    }

    /** [vector] minus [center], scaled to length one; unchanged when there is no usable centre. */
    private fun centred(vector: FloatArray, center: FloatArray?): FloatArray {
        if (center == null || center.size != vector.size) return vector
        val out = FloatArray(vector.size) { vector[it] - center[it] }
        var norm = 0.0
        for (x in out) norm += (x * x).toDouble()
        if (norm <= 1e-12) return vector // the vector is the average itself; there is nothing to separate
        val scale = (1.0 / Math.sqrt(norm)).toFloat()
        for (i in out.indices) out[i] *= scale
        return out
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

        /** Below this many vectors an average says little, so vectors are compared as they are. */
        const val MIN_VECTORS_FOR_CENTERING = 8
    }
}
