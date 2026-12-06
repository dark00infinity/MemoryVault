package com.memoryvault.app.ml.llm

import kotlinx.coroutines.flow.Flow

/**
 * One on-device language model runtime. The app chooses the runtime from the model file it finds
 * (see [com.memoryvault.app.ml.rag.LlmService]); everything above this interface is the same for
 * both. Every call to [generate] is stateless: earlier questions never leak into this one.
 */
/**
 * A shape the reply must have, enforced while the model writes it (the model can only choose tokens that keep the reply
 * inside the shape). Used for one-word judgements, which then cannot drift from the format. A runtime that cannot enforce
 * it ignores it, and the caller reads the reply as before.
 */
sealed interface OutputConstraint {
    /** The whole reply matches [pattern], for example `(YES|NO)`. */
    data class Regex(val pattern: String) : OutputConstraint
}

interface TextGenerator {

    /** True while a model is loaded and ready to generate. */
    val isLoaded: Boolean

    /** True when the loaded model can accept image input. */
    val supportsVision: Boolean get() = false

    /**
     * Loads the model in [path]. When [withVision] is false (default for text Q&A), the vision
     * encoder is not initialized, saving startup time and memory.
     */
    suspend fun load(path: String, withVision: Boolean = false): Boolean

    /** Frees the model. */
    suspend fun unload()

    /**
     * Streams the reply to [prompt] as pieces of text, at most [maxTokens] long. With [greedy] the most likely token is
     * taken every time (for one-word judgements, which should not vary between runs); otherwise the reply is sampled.
     * Not thread safe: the caller serialises calls.
     */
    fun generate(system: String, prompt: String, maxTokens: Int, greedy: Boolean = false, constraint: OutputConstraint? = null): Flow<String>

    /** Streams a reply grounded on an image ([jpegBytes]) plus [prompt]. */
    fun describeImage(system: String, jpegBytes: ByteArray, prompt: String, maxTokens: Int = 140): Flow<String> =
        kotlinx.coroutines.flow.emptyFlow()

    /** Interrupts a running [generate]. Safe to call at any time. */
    fun stop()

    companion object {
        /** File extension of the models the app runs (LiteRT-LM). */
        const val LITERT_EXTENSION = "litertlm"

        /** File extension of the GGUF models of the removed llama.cpp runtime; only used to delete old downloads. */
        const val LLAMA_EXTENSION = "gguf"
    }
}
