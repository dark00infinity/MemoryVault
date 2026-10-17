package com.memoryvault.app.ml.llm

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.memoryvault.app.ml.model.DeviceSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Google's LiteRT-LM runtime (".litertlm" models). On a Galaxy S24 it answers in about two seconds
 * on the GPU and four on the CPU, against 25 to 50 seconds for llama.cpp.
 *
 * It tries the GPU first and falls back to the CPU. Starting a GPU driver can crash the process
 * from native code, which cannot be caught, so a marker is written before the attempt and cleared
 * after it; if the marker is still there at the next start, the GPU crashed the app and is never
 * tried again on this phone.
 */
class LiteRtGenerator(private val context: Context) : TextGenerator {

    private val deviceCanRun: Boolean by lazy { DeviceSupport.evaluate(context) == DeviceSupport.Result.OK }
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var conversation: Conversation? = null

    override val isLoaded: Boolean get() = engine?.isInitialized() == true

    /** "gpu" or "cpu" once loaded; for diagnostics. */
    @Volatile
    var backendInUse: String = ""
        private set

    override suspend fun load(path: String): Boolean = withContext(Dispatchers.IO) {
        if (!deviceCanRun || !File(path).exists()) return@withContext false
        if (isLoaded) return@withContext true
        val tryGpu = !prefs.getBoolean(KEY_GPU_CRASHED, false) && !prefs.getBoolean(KEY_GPU_UNUSABLE, false)
        if (tryGpu) {
            prefs.edit().putBoolean(KEY_GPU_CRASHED, true).commit() // cleared below if nothing goes wrong
            val gpu = create(path, Backend.GPU(), "gpu")
            prefs.edit().putBoolean(KEY_GPU_CRASHED, false).putBoolean(KEY_GPU_UNUSABLE, gpu == null).apply()
            if (gpu != null) return@withContext true
        }
        create(path, Backend.CPU(), "cpu") != null
    }

    private fun create(path: String, backend: Backend, name: String): Engine? {
        return try {
            val config = EngineConfig(
                modelPath = path,
                backend = backend,
                maxNumTokens = MAX_CONTEXT_TOKENS,
                cacheDir = context.cacheDir.path,
            )
            val started = System.currentTimeMillis()
            Engine(config).also {
                it.initialize()
                engine = it
                backendInUse = name
                Log.i(TAG, "LiteRT-LM ready on the $name in ${System.currentTimeMillis() - started} ms")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "LiteRT-LM could not start on the $name", e)
            null
        }
    }

    override suspend fun unload() = withContext(Dispatchers.IO) {
        runCatching { conversation?.close() }
        conversation = null
        runCatching { engine?.close() }
        engine = null
        backendInUse = ""
    }

    override fun generate(system: String, prompt: String, maxTokens: Int): Flow<String> = callbackFlow {
        val loaded = engine ?: throw IllegalStateException("The language model is not loaded")
        val chat = loaded.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(system),
                samplerConfig = SamplerConfig(topK = TOP_K, topP = TOP_P, temperature = TEMPERATURE, seed = 0),
                maxOutputToken = maxTokens,
            ),
        )
        conversation = chat
        // The callback form: the Flow form of this library needs a newer kotlinx.coroutines than the app uses.
        chat.sendMessageAsync(
            prompt,
            object : MessageCallback {
                override fun onMessage(message: Message) {
                    trySend(message.toString())
                }

                override fun onDone() {
                    close()
                }

                override fun onError(throwable: Throwable) {
                    close(throwable)
                }
            },
        )
        awaitClose {
            runCatching { chat.cancelProcess() }
            runCatching { chat.close() }
            if (conversation === chat) conversation = null
        }
    }

    override fun stop() {
        runCatching { conversation?.cancelProcess() }
    }

    private companion object {
        const val TAG = "LiteRtGenerator"
        const val PREFS = "litert_runtime"
        const val KEY_GPU_CRASHED = "gpu_start_in_progress"
        const val KEY_GPU_UNUSABLE = "gpu_unusable"

        /** Room for the question, the retrieved text and the answer; a smaller window loads and runs faster. */
        const val MAX_CONTEXT_TOKENS = 4096
        const val TOP_K = 40
        const val TOP_P = 0.9
        const val TEMPERATURE = 0.3
    }
}
