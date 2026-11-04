package com.memoryvault.app.ml.embedding

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngine
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import java.io.File

/**
 * The LiteRT-LM embedding engine for EmbeddingGemma 2 (a .litertlm file). Kept in a class of its own so that the classes of
 * the library are only loaded when such a model is used, and TextEmbedderEngine stays easy to test.
 */
@OptIn(com.google.ai.edge.litertlm.ExperimentalApi::class)
class LiteRtEmbeddingBackend private constructor(private val engine: EmbeddingEngine) {

    /** The vector of [text] (the task text is already in front of it), [dimension] long and normalised; null on any failure. */
    fun embed(text: String, dimension: Int): FloatArray? = try {
        engine.computeEmbedding(listOf(InputData.Text(text)), EmbeddingOptions(true, true, dimension)).embedding
    } catch (e: Exception) {
        Log.e(TAG, "Embedding failed", e)
        null
    }

    fun close() = engine.close()

    companion object {
        private const val TAG = "LiteRtEmbedding"

        fun create(context: Context, model: File, maxInputTokens: Int): LiteRtEmbeddingBackend? = runCatching {
            val config = EmbeddingEngineConfig(modelPath = model.absolutePath, backend = Backend.CPU(), cacheDir = context.cacheDir.path, maxInputLength = maxInputTokens)
            LiteRtEmbeddingBackend(EmbeddingEngine(config).also { it.initialize() })
        }.onFailure { Log.e(TAG, "Failed to create the LiteRT-LM embedding engine", it) }.getOrNull()
    }
}
