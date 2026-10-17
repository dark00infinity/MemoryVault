package com.memoryvault.app.ml.rag

import com.memoryvault.app.ml.embedding.EmbedRole
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstraction over embedding generation. Uses MediaPipe's TextEmbedder with the
 * bundled Universal Sentence Encoder model; falls back to a deterministic hash
 * embedding if the embedder can't be created, so the pipeline always works.
 */
interface EmbeddingProvider {
    /** The model (and prompt format) behind the vectors this provider makes. */
    val modelId: String get() = "unknown"

    /** An embedding of saved text. */
    suspend fun embed(text: String): FloatArray

    /** An embedding of a question, for models that treat questions and saved text differently. */
    suspend fun embedQuery(text: String): FloatArray = embed(text)

    suspend fun embedBatch(texts: List<String>): List<FloatArray>
}

@Singleton
class EmbeddingService @Inject constructor(
    private val textEmbedder: TextEmbedderEngine,
) : EmbeddingProvider {

    override val modelId: String get() = textEmbedder.modelId

    override suspend fun embed(text: String): FloatArray = withContext(Dispatchers.Default) {
        textEmbedder.embed(text) ?: hashEmbed(text, FALLBACK_DIMS)
    }

    /**
     * The last few question embeddings are kept: a question typed into the search box is embedded
     * once for the live results and again when it is asked, and each costs about a second of CPU.
     */
    private val recentQueries = object : LinkedHashMap<String, FloatArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?) = size > RECENT_QUERIES
    }

    override suspend fun embedQuery(text: String): FloatArray = withContext(Dispatchers.Default) {
        synchronized(recentQueries) { recentQueries[text] }?.let { return@withContext it.clone() }
        val embedded = textEmbedder.embed(text, EmbedRole.QUERY)
        if (embedded == null) return@withContext hashEmbed(text, FALLBACK_DIMS)
        synchronized(recentQueries) { recentQueries[text] = embedded }
        embedded.clone()
    }

    override suspend fun embedBatch(texts: List<String>): List<FloatArray> = withContext(Dispatchers.Default) {
        texts.map { text -> textEmbedder.embed(text) ?: hashEmbed(text, FALLBACK_DIMS) }
    }

    /**
     * Deterministic hash-based embedding from character trigrams, L2-normalized.
     */
    fun hashEmbed(text: String, dims: Int): FloatArray {
        val vec = FloatArray(dims)
        val lower = text.lowercase()
        val ngrams = 3
        for (i in 0..lower.length - ngrams) {
            val ngram = lower.substring(i, i + ngrams)
            val idx = Math.floorMod(ngram.hashCode(), dims)
            vec[idx] += 1f
        }
        var sum = 0.0
        for (v in vec) sum += (v * v).toDouble()
        val norm = Math.sqrt(sum).toFloat().coerceAtLeast(1e-8f)
        for (i in vec.indices) vec[i] = vec[i] / norm
        return vec
    }

    companion object {
        private const val FALLBACK_DIMS = 100
        private const val RECENT_QUERIES = 32
    }
}
