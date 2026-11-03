package com.memoryvault.app.ml.llm

import android.content.Context
import android.util.Log
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import com.arm.aichat.isModelLoaded
import com.memoryvault.app.ml.model.DeviceSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

/** The llama.cpp runtime (GGUF models), kept for phones the newer runtime cannot use and for comparison. */
class LlamaCppGenerator(private val context: Context) : TextGenerator {

    // Checked once: loading the native engine on a phone it cannot run on would crash the app.
    private val deviceCanRun: Boolean by lazy { DeviceSupport.evaluate(context) == DeviceSupport.Result.OK }

    private val engine: InferenceEngine by lazy { AiChat.getInferenceEngine(context) }

    override val isLoaded: Boolean get() = deviceCanRun && engine.state.value.isModelLoaded

    override suspend fun load(path: String): Boolean = withContext(Dispatchers.IO) {
        if (!deviceCanRun) return@withContext false
        if (engine.state.value.isModelLoaded) return@withContext true
        if (!File(path).exists()) return@withContext false
        try {
            // The native library initialises asynchronously after the engine is created.
            withTimeout(ENGINE_INIT_TIMEOUT_MS) {
                engine.state.first { it is InferenceEngine.State.Initialized || it is InferenceEngine.State.Error }
            }
            if (engine.state.value is InferenceEngine.State.Error) engine.cleanUp()
            engine.loadModel(path)
            true
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Inference engine did not start", e)
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Model load failed", e)
            runCatching { engine.cleanUp() }
            false
        }
    }

    override suspend fun unload() = withContext(Dispatchers.IO) {
        if (deviceCanRun && engine.state.value.isModelLoaded) runCatching { engine.cleanUp() }
        Unit
    }

    /** Setting the system prompt resets the native conversation, which keeps every call stateless. */
    /** This engine samples the same way for every call; [greedy] is not available here. */
    override fun generate(system: String, prompt: String, maxTokens: Int, greedy: Boolean, constraint: OutputConstraint?): Flow<String> =
        kotlinx.coroutines.flow.flow {
            engine.setSystemPrompt(system)
            engine.sendUserPrompt(prompt, maxTokens).collect { emit(it) }
        }

    override fun stop() {
        if (deviceCanRun) engine.stopGeneration()
    }

    private companion object {
        const val TAG = "LlamaCppGenerator"
        const val ENGINE_INIT_TIMEOUT_MS = 30_000L
    }
}
