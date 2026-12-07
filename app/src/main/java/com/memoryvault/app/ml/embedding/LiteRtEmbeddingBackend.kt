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

    /** What came back for one text: the vector, or, for a text over the engine's length, how many tokens it was and the limit. */
    class Outcome(val vector: FloatArray?, val tokens: Int? = null, val limit: Int? = null)

    /** The vector of [text] (the task text is already in front of it), [dimension] long and normalised. */
    fun embed(text: String, dimension: Int): Outcome = try {
        Outcome(engine.computeEmbedding(listOf(InputData.Text(text)), EmbeddingOptions(true, true, dimension)).embedding)
    } catch (e: Exception) {
        val rejected = tooLong(e.message ?: e.cause?.message)
        if (rejected == null) Log.e(TAG, "Embedding failed", e) else Log.w(TAG, "Text of ${rejected.first} tokens is over the limit of ${rejected.second}")
        Outcome(null, rejected?.first, rejected?.second)
    }

    fun close() = engine.close()

    companion object {
        private const val TAG = "LiteRtEmbedding"

        /** Device tests only (IndexingStepsTest): the app always embeds on the CPU. */
        @Volatile
        var useGpuForTest: Boolean = false

        /** What the engine last started runs on: "CPU" in the app. Checked by IndexingScaleTest. */
        @Volatile
        var activeBackend: String? = null
            private set

        /**
         * How many CPU threads embedding may use. Four keeps part of the phone free at no cost in time: 300 items took 74 s,
         * against 71 s with the engine's own choice and 111 s with two threads (Galaxy S24).
         */
        @Volatile
        var cpuThreads: Int? = 4

        private val TOO_LONG = Regex("""Input sequence length \((\d+)\) exceeds maximum supported signature length \((\d+)\)""")

        /** (tokens, limit) when [message] is the engine's "input too long" error; the engine is still usable after it. */
        fun tooLong(message: String?): Pair<Int, Int>? =
            message?.let { TOO_LONG.find(it) }?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }

        internal fun isolatedCacheDir(context: Context, model: File, maxInputTokens: Int): File {
            val safeName = model.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            return File(context.cacheDir, "litert_embed/${safeName}_l$maxInputTokens").apply { mkdirs() }
        }

        fun create(context: Context, model: File, maxInputTokens: Int): LiteRtEmbeddingBackend? = runCatching {
            val gpu = useGpuForTest
            val cacheDir = isolatedCacheDir(context, model, maxInputTokens).path
            val config = EmbeddingEngineConfig(
                modelPath = model.absolutePath,
                backend = if (gpu) Backend.GPU() else Backend.CPU(cpuThreads, cpuThreads),
                cacheDir = cacheDir,
                maxInputLength = maxInputTokens,
            )
            LiteRtEmbeddingBackend(EmbeddingEngine(config).also { it.initialize() }).also {
                activeBackend = if (gpu) "GPU" else "CPU"
                Log.i(TAG, "Embedding engine started on the $activeBackend" + if (gpu) "" else ", $cpuThreads threads")
            }
        }.onFailure { Log.e(TAG, "Failed to create the LiteRT-LM embedding engine", it) }.getOrNull()
    }
}
