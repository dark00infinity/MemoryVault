package com.memoryvault.app.ml.embedding

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin wrapper over MediaPipe's TextEmbedder using the Universal Sentence Encoder
 * model bundled in assets, so embeddings need no download or setup.
 * Returns null on any failure so callers can fall back instead of crashing.
 */
@Singleton
class TextEmbedderEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val embedder: TextEmbedder? by lazy {
        runCatching {
            val options = TextEmbedder.TextEmbedderOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL_ASSET).build())
                .setL2Normalize(true)
                .build()
            TextEmbedder.createFromOptions(context, options)
        }.onFailure { Log.e(TAG, "Failed to create TextEmbedder", it) }.getOrNull()
    }

    @Synchronized
    fun embed(text: String): FloatArray? {
        val engine = embedder ?: return null
        return runCatching {
            engine.embed(text).embeddingResult().embeddings().firstOrNull()?.floatEmbedding()
        }.onFailure { Log.e(TAG, "Embedding failed", it) }.getOrNull()
    }

    companion object {
        private const val TAG = "TextEmbedderEngine"
        private const val MODEL_ASSET = "universal_sentence_encoder.tflite"
    }
}
