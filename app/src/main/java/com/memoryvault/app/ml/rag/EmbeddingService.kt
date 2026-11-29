package com.memoryvault.app.ml.rag

import com.memoryvault.app.ml.embedding.EmbedRole
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstraction over embedding generation. Uses MediaPipe's TextEmbedder: EmbeddingGemma once it has been downloaded,
 * the small Universal Sentence Encoder bundled in the app until then. If the embedder can't make a vector for a saved
 * text, a deterministic hash stand-in is returned under its own model name (kept out of the search index and always
 * due for re-embedding); for a question there is no stand-in, and search then relies on the keyword results.
 */
interface EmbeddingProvider {
    /** The model (and prompt format) behind the vectors this provider makes. */
    val modelId: String get() = "unknown"

    /** An embedding of saved text. */
    suspend fun embed(text: String): FloatArray

    /**
     * An embedding of a question, for models that treat questions and saved text differently. An empty array means the
     * question could not be embedded: there is no stand-in, so a caller searches without the vector index.
     */
    suspend fun embedQuery(text: String): FloatArray = embed(text)

    suspend fun embedBatch(texts: List<String>): List<FloatArray>
}

/** A vector and the model that made it, so a stand-in vector is never recorded as the real model's. */
class Embedded(val vector: FloatArray, val modelId: String)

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
        // Kept per model: after a change of search model, the earlier model's vector for the same question is of no use.
        val model = textEmbedder.modelId
        val key = "$model\n$text"
        synchronized(recentQueries) { recentQueries[key] }?.let { return@withContext it.clone() }
        val embedded = textEmbedder.embed(text, EmbedRole.QUERY)
        // No stand-in vector: one made from trigrams is not comparable with real vectors, so it would only rank at random
        // (and, at another length, make the index throw away the real vectors and be rebuilt).
        if (embedded == null) return@withContext FloatArray(0)
        // Not kept when the model changed while this was being made: it is not known which of the two made it.
        if (textEmbedder.modelId == model) synchronized(recentQueries) { recentQueries[key] = embedded }
        embedded.clone()
    }

    override suspend fun embedBatch(texts: List<String>): List<FloatArray> = embedLabelled(texts).map { it.vector }

    /**
     * Like [embedBatch], but each vector says which model made it. When the engine cannot produce
     * one, a stand-in made from character trigrams is returned under [FALLBACK_MODEL_ID]: it keeps
     * the pipeline running, but it is not comparable with real vectors, so it must never be saved
     * under the real model's name (it would then be searched as if it were, and never re-embedded).
     */
    suspend fun embedLabelled(texts: List<String>): List<Embedded> = withContext(Dispatchers.Default) {
        texts.map { text ->
            val real = textEmbedder.embed(text)
            if (real != null) Embedded(real, textEmbedder.modelId) else Embedded(hashEmbed(text, FALLBACK_DIMS), FALLBACK_MODEL_ID)
        }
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

        /** Stored with vectors that did not come from a real model; always counts as needing an embedding. */
        const val FALLBACK_MODEL_ID = "fallback-trigram-hash"
        private const val RECENT_QUERIES = 32
    }
}
