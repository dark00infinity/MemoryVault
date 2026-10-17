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
 * Thin wrapper over MediaPipe's TextEmbedder. By default it uses the Universal Sentence Encoder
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

    /** Uses the model in [file], or the bundled one when null. Takes effect for the next embedding. */
    @Synchronized
    fun useModel(file: File?) {
        if (file == modelFile && created) return
        runCatching { embedder?.close() }
        embedder = null
        created = false
        modelFile = file
    }

    /**
     * Names the model and prompt format in use. Saved with every vector; change it whenever the
     * model file or the way text is prefixed changes, so old vectors are rebuilt rather than mixed in.
     */
    val modelId: String
        @Synchronized get() = if (modelFile != null) EMBEDDING_GEMMA_ID else BUNDLED_ID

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

    @Synchronized
    fun embed(text: String, role: EmbedRole = EmbedRole.DOCUMENT): FloatArray? {
        val engine = ensureEmbedder() ?: return null
        return runCatching {
            val result = if (modelFile != null) engine.embed(text, formatFor(role)) else engine.embed(text)
            result.embeddingResult().embeddings().firstOrNull()?.floatEmbedding()
        }.onFailure { Log.e(TAG, "Embedding failed", it) }.getOrNull()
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
        private const val MODEL_ASSET = "universal_sentence_encoder.tflite"
        const val BUNDLED_ID = "use-100-v1"
        const val EMBEDDING_GEMMA_ID = "embeddinggemma-300m-int4-p1"
    }
}
