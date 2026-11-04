package com.memoryvault.app.ml.embedding

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** What a piece of text is being embedded for. Models that distinguish the two format them differently. */
enum class EmbedRole { DOCUMENT, QUERY }

/**
 * Thin wrapper over MediaPipe's TextEmbedder, and, for a model file ending in .litertlm (EmbeddingGemma 2), over the
 * LiteRT-LM embedding engine. By default it uses the Universal Sentence Encoder
 * bundled in assets, so embeddings need no download or setup. Once the better downloaded model
 * (EmbeddingGemma) is in place, [useModel] switches to it. Returns null on any failure so callers
 * can fall back instead of crashing.
 */
@Singleton
class TextEmbedderEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var modelFile: File? = null
    private var embedder: TextEmbedder? = null
    private var created = false
    private var liteRt: LiteRtEmbeddingBackend? = null

    /** True when the model in use is a LiteRT-LM file (EmbeddingGemma 2) rather than a MediaPipe .task file. */
    private val usesLiteRt: Boolean get() = modelFile?.extension.equals("litertlm", ignoreCase = true)

    /**
     * EmbeddingGemma 2 only: the length of the vectors, one of 768 (native), 512, 256 or 128 (Matryoshka). Part of [modelId], so
     * vectors of different lengths are never compared. Changing it after items were read makes them be read again.
     */
    @Volatile
    var outputDimension: Int = DEFAULT_V2_DIMENSION

    /** EmbeddingGemma 2 only: the task text put before a question (see the model card), measured as a variant (-e prefix). */
    @Volatile
    var queryPrefix: String = V2_QUERY_PREFIX_SEARCH

    /** Uses the model in [file], or the bundled one when null. Takes effect for the next embedding. */
    @Synchronized
    fun useModel(file: File?) {
        if (file == modelFile && created) return
        runCatching { embedder?.close() }
        runCatching { liteRt?.close() }
        embedder = null
        liteRt = null
        created = false
        modelFile = file
    }

    /**
     * Names the model and prompt format in use. Saved with every vector; change it whenever the
     * model file or the way text is prefixed changes, so old vectors are rebuilt rather than mixed in.
     */
    val modelId: String
        @Synchronized get() = when {
            usesLiteRt -> "$EMBEDDING_GEMMA2_ID-d$outputDimension-p1"
            modelFile != null -> EMBEDDING_GEMMA_ID
            else -> BUNDLED_ID
        }

    /** True when the current model formats text by task and role (EmbeddingGemma). */
    @get:Synchronized
    val usesDownloadedModel: Boolean get() = modelFile != null

    @Synchronized
    private fun ensureEmbedder(): TextEmbedder? {
        if (created) return embedder
        created = true
        embedder = runCatching {
            val file = modelFile
            val base = BaseOptions.builder()
                .setModelAssetPath(file?.absolutePath ?: MODEL_ASSET)
                .build()
            val options = TextEmbedder.TextEmbedderOptions.builder()
                .setBaseOptions(base)
                .setL2Normalize(true)
                .build()
            TextEmbedder.createFromOptions(context, options)
        }.onFailure { Log.e(TAG, "Failed to create TextEmbedder", it) }.getOrNull()
        return embedder
    }

    /**
     * When the model rejects a text for being over its 512 tokens, embed the beginning of it instead of nothing. Without
     * this a chunk that long got no vector (about 1,500 characters of prose or 1,100-1,250 of a bill, measured on a
     * Galaxy S24), was kept out of the index and was only found by keyword. The saved quality sets have no chunk that
     * long, so they cannot show a difference; it is a switch only so that the old behaviour can be measured. The proper
     * fix is chunks sized to the limit (task P4.1). The reset after a failed run (below) does not depend on this.
     */
    @Volatile
    var truncateLongText: Boolean = true

    @Synchronized
    fun embed(text: String, role: EmbedRole = EmbedRole.DOCUMENT): FloatArray? {
        if (usesLiteRt) return embedWithLiteRt(text, role)
        var attempt = text
        repeat(MAX_ATTEMPTS) {
            val engine = ensureEmbedder() ?: return null
            try {
                val result = if (modelFile != null) engine.embed(attempt, formatFor(role)) else engine.embed(attempt)
                return result.embeddingResult().embeddings().firstOrNull()?.floatEmbedding()
            } catch (e: Exception) {
                Log.e(TAG, "Embedding failed", e)
                // A run that failed leaves MediaPipe's graph unusable: every later text, however short, fails as well until
                // the process restarts (seen on a Galaxy S24 after one 1,300-token chunk). A new embedder is made for the next call.
                resetEmbedder()
                val tokens = EmbedderLimits.rejectedTokens(e.message ?: e.cause?.message)
                if (!truncateLongText || tokens == null) return null
                val keep = EmbedderLimits.charsToKeep(attempt, tokens)
                if (keep >= attempt.length) return null
                Log.w(TAG, "Text of $tokens tokens is over the limit; trying the first $keep of ${attempt.length} characters")
                attempt = attempt.take(keep)
            }
        }
        return null
    }

    /**
     * EmbeddingGemma 2 through the LiteRT-LM engine. It takes up to 8,192 tokens, so nothing is cut here. The task text is
     * put in front of the text by this code (the model was trained with it): "task: ... | query: " for a question and
     * "title: none | text: " for a saved text (a title, when there is one, is part of the text, as with the first model).
     */
    @Synchronized
    private fun embedWithLiteRt(text: String, role: EmbedRole): FloatArray? {
        val file = modelFile ?: return null
        val backend = liteRt ?: LiteRtEmbeddingBackend.create(context, file, V2_MAX_INPUT_TOKENS)?.also { liteRt = it } ?: return null
        val prefix = if (role == EmbedRole.QUERY) queryPrefix else V2_DOCUMENT_PREFIX
        var attempt = text
        repeat(MAX_ATTEMPTS) {
            val outcome = backend.embed(prefix + attempt, outputDimension)
            outcome.vector?.let { return it }
            val tokens = outcome.tokens
            val limit = outcome.limit
            if (tokens == null || limit == null || !truncateLongText) {
                // Like the first model: after a failed run the engine is made again for the next text.
                runCatching { backend.close() }
                liteRt = null
                return null
            }
            // Over the engine's length (the engine says by how much): embed the beginning instead of nothing.
            attempt = attempt.take((attempt.length.toLong() * limit * 9 / (tokens * 10L)).toInt().coerceAtLeast(1))
        }
        return null
    }

    /** Throws the embedder away so that the next call builds a new one (the model file is read again). */
    @Synchronized
    private fun resetEmbedder() {
        runCatching { embedder?.close() }
        embedder = null
        created = false
    }

    private fun formatFor(role: EmbedRole): TextEmbedder.TextFormatContext = when (role) {
        EmbedRole.QUERY -> TextEmbedder.TextFormatContext.builder()
            .setTaskType(TextEmbedder.EmbeddingType.RETRIEVAL_QUERY)
            .setRole(TextEmbedder.TextRole.QUERY)
            .build()
        EmbedRole.DOCUMENT -> TextEmbedder.TextFormatContext.builder()
            .setTaskType(TextEmbedder.EmbeddingType.RETRIEVAL_DOCUMENT)
            .setRole(TextEmbedder.TextRole.DOCUMENT)
            .build()
    }

    companion object {
        private const val TAG = "TextEmbedderEngine"
        private const val MAX_ATTEMPTS = 3
        private const val MODEL_ASSET = "universal_sentence_encoder.tflite"
        const val BUNDLED_ID = "use-100-v1"
        const val EMBEDDING_GEMMA_ID = "embeddinggemma-300m-int4-p1"
        const val EMBEDDING_GEMMA2_ID = "embeddinggemma2-270m-int4"
        const val DEFAULT_V2_DIMENSION = 768
        const val V2_MAX_INPUT_TOKENS = 2048

        // The 8,192-token size made the phone kill the app for lack of memory; 2,048 tokens hold the longest chunks (about 3,300 characters).
        const val V2_QUERY_PREFIX_SEARCH = "task: search result | query: "
        const val V2_QUERY_PREFIX_QA = "task: question answering | query: "
        const val V2_DOCUMENT_PREFIX = "title: none | text: "
    }
}
