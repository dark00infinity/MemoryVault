package com.memoryvault.app.ml.llm

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.BackendType
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.Modality
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import com.google.ai.edge.litertlm.ThinkingConfig
import com.memoryvault.app.BuildConfig
import com.memoryvault.app.ml.model.DeviceSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.memoryvault.app.core.data.repository.ModelCatalog
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/**
 * Google's LiteRT-LM runtime (".litertlm" models). On a Galaxy S24 it answers in about two seconds
 * on the GPU and four on the CPU, against 25 to 50 seconds for llama.cpp.
 *
 * It tries the GPU first and falls back to the CPU. Starting a GPU driver can crash the process
 * from native code, which cannot be caught, so a marker is written before the attempt and cleared
 * after it; if the marker is still there at the next start, the GPU crashed the app and is never
 * tried again on this phone.
 */
@OptIn(com.google.ai.edge.litertlm.ExperimentalApi::class)
class LiteRtGenerator(private val context: Context) : TextGenerator {

    private val deviceCanRun: Boolean by lazy { DeviceSupport.evaluate(context) == DeviceSupport.Result.OK }
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var conversation: Conversation? = null

    override val isLoaded: Boolean get() = engine?.isInitialized() == true

    @Volatile
    private var visionEnabled: Boolean = false

    @Volatile
    private var visionRequested: Boolean = false

    @Volatile
    private var modelSupportsThinking: Boolean = false

    private val ioCloseScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingCloseJobs: MutableSet<Job> = Collections.synchronizedSet(mutableSetOf())

    private fun closeConversationAsync(chat: Conversation) {
        if (conversation === chat) conversation = null
        // Offload native Conversation.close() onto IO so MessageCallback threads never
        // self-join their own native LiteRT-LM worker thread (from Google AI Edge Gallery).
        // Started lazily so the job is in the set before it can finish and remove itself.
        val closeJob = ioCloseScope.launch(start = CoroutineStart.LAZY) {
            runCatching { chat.cancelProcess() }
            runCatching { chat.close() }
        }
        pendingCloseJobs.add(closeJob)
        closeJob.invokeOnCompletion { pendingCloseJobs.remove(closeJob) }
        closeJob.start()
    }

    /** The engine takes one conversation at a time: the previous one must be fully closed before a new one is made. */
    private suspend fun awaitPendingCloses() {
        for (job in pendingCloseJobs.toList()) job.join()
    }

    override val supportsVision: Boolean get() = isLoaded && visionEnabled

    /** "gpu" or "cpu" once loaded; for diagnostics. */
    @Volatile
    var backendInUse: String = ""
        private set

    /** True after a load that failed because a GPU-only file could not start on the GPU. */
    @Volatile
    var gpuFileFailed: Boolean = false
        private set

    private var attemptedGpuThisSession = false

    override suspend fun load(path: String, withVision: Boolean): Boolean = withContext(Dispatchers.IO) {
        gpuFileFailed = false
        if (!deviceCanRun || !File(path).exists()) return@withContext false
        if (isLoaded) {
            if (visionRequested == withVision) return@withContext true
            unload()
        }
        visionRequested = withVision
        val version = BuildConfig.VERSION_CODE
        val now = System.currentTimeMillis()
        // The start marker still set means the last GPU attempt never finished: it took the process down, or the person or the
        // system stopped the app during the load, which takes about 12 seconds. Only repeated cases count as the GPU's fault.
        if (!withVision && prefs.getBoolean(KEY_GPU_CRASHED, false)) {
            val interrupted = prefs.getInt(KEY_GPU_INTERRUPTED, 0) + 1
            val editor = prefs.edit().putBoolean(KEY_GPU_CRASHED, false).putInt(KEY_GPU_INTERRUPTED, interrupted)
            if (GpuRetry.givesUpAfter(interrupted)) editor.putInt(KEY_GPU_CRASHED_VERSION, version).remove(KEY_GPU_INTERRUPTED)
            editor.commit()
        }
        val tryGpu = !forceCpu && GpuRetry.shouldTry(
            crashedOnVersion = prefs.getInt(KEY_GPU_CRASHED_VERSION, GpuRetry.NONE),
            failedAt = prefs.getLong(KEY_GPU_FAILED_AT, 0L),
            failedOnVersion = prefs.getInt(KEY_GPU_FAILED_VERSION, GpuRetry.NONE),
            currentVersion = version,
            now = now,
            firstAttemptThisSession = !attemptedGpuThisSession,
        )
        if (tryGpu) {
            if (!withVision) {
                attemptedGpuThisSession = true
                prefs.edit().putBoolean(KEY_GPU_CRASHED, true).commit() // cleared below if nothing goes wrong
            }
            val gpu = if (simulatesGpuFailure()) null else create(path, Backend.GPU(), "gpu", withVision)
            if (!withVision) {
                val editor = prefs.edit().putBoolean(KEY_GPU_CRASHED, false).remove(LEGACY_KEY_GPU_UNUSABLE)
                if (gpu == null) {
                    editor.putLong(KEY_GPU_FAILED_AT, now).putInt(KEY_GPU_FAILED_VERSION, version)
                } else {
                    editor.remove(KEY_GPU_FAILED_AT).remove(KEY_GPU_FAILED_VERSION).remove(KEY_GPU_CRASHED_VERSION).remove(KEY_GPU_INTERRUPTED)
                }
                editor.commit()
            }
            if (gpu != null) return@withContext true
        }
        if (ModelCatalog.isGpuOnly(path)) {
            // This file holds nothing the CPU can run. The person chooses what happens next (AiModelManager).
            if (!withVision) gpuFileFailed = true
            return@withContext false
        }
        create(path, Backend.CPU(), "cpu", withVision) != null
    }

    /** Debug builds only: the GPU acts as if it failed to start, to test the fallback screen on a phone whose GPU works. */
    fun simulatesGpuFailure(): Boolean = BuildConfig.DEBUG && prefs.getBoolean(KEY_SIMULATE_GPU_FAILURE, false)

    fun setSimulateGpuFailure(on: Boolean) {
        prefs.edit().putBoolean(KEY_SIMULATE_GPU_FAILURE, on).commit()
    }

    /** Forgets an earlier failure when the person explicitly switches back to the faster model. */
    fun forgetGpuFailures() {
        attemptedGpuThisSession = false
        prefs.edit()
            .remove(KEY_GPU_CRASHED_VERSION)
            .remove(KEY_GPU_FAILED_AT)
            .remove(KEY_GPU_FAILED_VERSION)
            .remove(KEY_GPU_INTERRUPTED)
            .remove(LEGACY_KEY_GPU_UNUSABLE)
            .commit()
    }

    private fun create(path: String, backend: Backend, name: String, withVision: Boolean): Engine? {
        val visionCandidates = if (!withVision) {
            listOf<Backend?>(null)
        } else {
            visionBackendsToTry(path, preferGpu = name == "gpu" && !DeviceSupport.isSlowMaliGpu()).ifEmpty { return null }
        }
        val type = activationDataType ?: if (name == "gpu" && android.os.Build.MODEL.equals("SM-F741B", ignoreCase = true) && ModelCatalog.isGpuOnly(path)) {
            com.google.ai.edge.litertlm.ActivationDataType.FLOAT32
        } else {
            null
        }
        var supportsThinking = false
        var supportsSpeculative = false
        var modelMaxTokens = 0
        runCatching {
            ModelInfo.from(path).use { info ->
                modelMaxTokens = info.maxContextTokens()
                if (info is ModelInfo.Llm) {
                    supportsThinking = info.supportsThinking()
                    supportsSpeculative = info.hasSpeculativeDecodingSupport()
                }
            }
        }
        val effectiveMaxTokens = if (modelMaxTokens in 1 until maxContextTokens) modelMaxTokens else maxContextTokens
        val modelSpec = File(path).name

        for (visionBackend in visionCandidates) {
            val isolatedCache = isolatedCacheDir(context, modelSpec, visionBackend != null, effectiveMaxTokens).path
            try {
                val specConfig = speculativeDecoding?.let {
                    SpeculativeDecodingConfig(
                        if (it) SpeculativeDecodingMode.ON else SpeculativeDecodingMode.OFF,
                    )
                }
                val config = EngineConfig(
                    modelPath = path,
                    backend = backend,
                    visionBackend = visionBackend,
                    maxNumTokens = effectiveMaxTokens,
                    maxNumImages = if (visionBackend != null) 1 else null,
                    cacheDir = isolatedCache,
                    activationDataType = type,
                    speculativeDecodingConfig = specConfig,
                )
                val started = System.currentTimeMillis()
                ExperimentalFlags.enableBenchmark = benchmark
                val initialized = Engine(config)
                try {
                    initialized.initialize()
                } catch (t: Throwable) {
                    runCatching { initialized.close() }
                    throw t
                } finally {
                    ExperimentalFlags.enableBenchmark = false
                }
                engine = initialized
                backendInUse = name
                visionEnabled = visionBackend != null
                modelSupportsThinking = supportsThinking
                Log.i(
                    TAG,
                    "LiteRT-LM ready on the $name in ${System.currentTimeMillis() - started} ms " +
                        "(vision=$visionEnabled, maxTokens=$effectiveMaxTokens, modelMax=$modelMaxTokens, " +
                        "thinking=$supportsThinking, speculative=$supportsSpeculative)",
                )
                return initialized
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "LiteRT-LM could not start on the $name (vision=${visionBackend != null})", e)
            }
        }
        return null
    }

    override suspend fun unload() = withContext(Dispatchers.IO) {
        val activeChat = conversation
        conversation = null
        if (activeChat != null) {
            runCatching { activeChat.cancelProcess() }
            runCatching { activeChat.close() }
        }
        for (job in pendingCloseJobs.toList()) {
            runCatching { job.join() }
        }
        runCatching { engine?.close() }
        engine = null
        backendInUse = ""
        visionEnabled = false
        visionRequested = false
        modelSupportsThinking = false
    }

    override fun describeImage(system: String, jpegBytes: ByteArray, prompt: String, maxTokens: Int): Flow<String> = callbackFlow {
        val loaded = engine ?: throw IllegalStateException("The language model is not loaded")
        if (!visionEnabled) {
            close()
            return@callbackFlow
        }
        awaitPendingCloses()
        val chat = loaded.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(system),
                samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0, seed = 0),
                maxOutputToken = maxTokens,
                thinkingConfig = if (modelSupportsThinking) ThinkingConfig(enableThinking = false) else null,
            ),
        )
        conversation = chat
        val contents = Contents.of(Content.ImageBytes(jpegBytes), Content.Text(prompt))
        chat.sendMessageAsync(
            contents,
            callback = object : MessageCallback {
                override fun onMessage(message: Message) {
                    trySend(message.toString())
                }

                override fun onDone() {
                    if (benchmark) logBenchmark(chat)
                    close()
                }

                override fun onError(throwable: Throwable) {
                    close(throwable)
                }
            },
            extraContext = NO_THINKING_CONTEXT,
        )
        awaitClose { closeConversationAsync(chat) }
    }

    override fun generate(system: String, prompt: String, maxTokens: Int, greedy: Boolean, constraint: OutputConstraint?): Flow<String> = callbackFlow {
        val loaded = engine ?: throw IllegalStateException("The language model is not loaded")
        awaitPendingCloses()
        val chat = loaded.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(system),
                // A judgement (a one-word verdict) takes the most likely token every time; only answers are sampled.
                samplerConfig = if (greedy) {
                    SamplerConfig(topK = 1, topP = 1.0, temperature = temperature, seed = 0)
                } else {
                    SamplerConfig(topK = TOP_K, topP = TOP_P, temperature = temperature, seed = 0)
                },
                maxOutputToken = maxTokens,
                thinkingConfig = if (modelSupportsThinking) ThinkingConfig(enableThinking = false) else null,
                // The library only sets up its constrained decoding when asked to, which costs a little at start.
                enableResponseFormat = constraint != null,
            ),
        )
        conversation = chat
        val format = when (constraint) {
            is OutputConstraint.Regex -> ResponseFormat.regex(constraint.pattern)
            null -> null
        }
        // The callback form: the Flow form of this library needs a newer kotlinx.coroutines than the app uses.
        chat.sendMessageAsync(
            prompt,
            callback = object : MessageCallback {
                override fun onMessage(message: Message) {
                    val text = message.toString()
                    val sent = trySend(text).isSuccess
                    trace?.invoke("onMessage sent=$sent length=${text.length}")
                }

                override fun onDone() {
                    trace?.invoke("onDone")
                    if (benchmark) logBenchmark(chat)
                    close()
                }

                override fun onError(throwable: Throwable) {
                    close(throwable)
                }
            },
            extraContext = NO_THINKING_CONTEXT,
            responseFormat = format,
        )
        awaitClose { closeConversationAsync(chat) }
    }

    override fun stop() {
        runCatching { conversation?.cancelProcess() }
    }

    companion object {
        const val TAG = "LiteRtGenerator"
        const val PREFS = "litert_runtime"
        const val KEY_GPU_CRASHED = "gpu_start_in_progress"
        /** Earlier versions turned the GPU off for good after one failure; that flag is ignored and removed. */
        const val LEGACY_KEY_GPU_UNUSABLE = "gpu_unusable"
        const val KEY_GPU_CRASHED_VERSION = "gpu_crashed_on_version"
        const val KEY_GPU_FAILED_AT = "gpu_failed_at"
        const val KEY_GPU_FAILED_VERSION = "gpu_failed_on_version"
        const val KEY_SIMULATE_GPU_FAILURE = "simulate_gpu_failure"
        const val KEY_GPU_INTERRUPTED = "gpu_start_interrupted"

        /** Room for the question, the retrieved text and the answer; a smaller window loads and runs faster. */
        const val MAX_CONTEXT_TOKENS = 4096
        const val TOP_K = 40
        const val TOP_P = 0.9
        const val TEMPERATURE = 0.3
        private val NO_THINKING_CONTEXT: Map<String, Any> = mapOf("enable_thinking" to false)

        internal fun isolatedCacheDir(context: Context, modelFileName: String, withVision: Boolean, maxTokens: Int): File {
            val safeName = modelFileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            return File(context.cacheDir, "litert_llm/${safeName}_v${if (withVision) 1 else 0}_t$maxTokens").apply { mkdirs() }
        }

        // Knobs for measuring (harness arguments -e temperature, -e maxTokens, -e speculative, -e bench). The app's own
        // values are the defaults; none of these is changed by the app itself.
        @Volatile var temperature: Double = TEMPERATURE
        @Volatile var maxContextTokens: Int = MAX_CONTEXT_TOKENS

        /** Speculative decoding (a small draft model guesses ahead); null leaves the library's default. Some GPUs get slower with it. */
        @Volatile var speculativeDecoding: Boolean? = null

        /** For finding lost text: told when the library delivers a piece (and whether it was passed on) and when it is done. Null in the app. */
        @Volatile var trace: ((String) -> Unit)? = null

        /** Logs time to first token and tokens per second after every reply (tag LiteRtBench). */
        @Volatile var benchmark: Boolean = false

        /**
         * The number type of the model's activations; null leaves the library's choice. On the S24 GPU the long-document set
         * lost digits when the model copied them (16 garbled values in 88 answers) and the CPU lost none: measured with
         * -e activation f32 | f16 to see whether the GPU's half precision is the cause.
         */
        @Volatile var activationDataType: com.google.ai.edge.litertlm.ActivationDataType? = null

        /** Skips the GPU and runs on the CPU (harness -e backend cpu), to measure the CPU path before llama.cpp goes (task P9.4). */
        @Volatile var forceCpu: Boolean = false

        fun supportsVision(path: String): Boolean = runCatching {
            val file = File(path)
            if (!file.exists() || file.length() <= 0L) return@runCatching false
            ModelInfo.from(file.absolutePath).use { info ->
                info.inputModalities().vision && info.supportedBackends(Modality.VISION).isNotEmpty()
            }
        }.getOrDefault(false)

        private fun visionBackendsToTry(path: String, preferGpu: Boolean): List<Backend> = runCatching {
            ModelInfo.from(path).use { info ->
                if (!info.inputModalities().vision) return@use emptyList()
                val backends = info.supportedBackends(Modality.VISION)
                buildList {
                    if (preferGpu && BackendType.GPU in backends) add(Backend.GPU())
                    if (BackendType.CPU in backends) add(Backend.CPU())
                    if (!preferGpu && BackendType.GPU in backends) add(Backend.GPU())
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun logBenchmark(chat: com.google.ai.edge.litertlm.Conversation) {
        runCatching {
            val info = chat.getBenchmarkInfo()
            Log.i(
                "LiteRtBench",
                "backend=$backendInUse ttft=${"%.2f".format(info.timeToFirstTokenInSecond)}s prefill=${info.lastPrefillTokenCount} tokens " +
                    "at ${"%.0f".format(info.lastPrefillTokensPerSecond)}/s decode=${info.lastDecodeTokenCount} tokens at ${"%.1f".format(info.lastDecodeTokensPerSecond)}/s",
            )
        }
    }
}

/**
 * When to try the GPU again after it failed on this phone. One failure used to turn it off for good, which left a phone
 * on the slower CPU path for ever after a passing problem (another app holding GPU memory). A start that crashed the
 * whole process is retried only by a new version of the app. A clean failure gets one new attempt each session,
 * then waits until a new version or [RETRY_AFTER_MILLIS] before another attempt in the same session.
 */
object GpuRetry {
    const val NONE = -1
    const val RETRY_AFTER_MILLIS = 7L * 24 * 60 * 60 * 1000

    /** GPU starts in a row that never finished before it counts as a crash of the GPU. */
    const val INTERRUPTIONS_BEFORE_GIVING_UP = 2

    fun givesUpAfter(interruptions: Int): Boolean = interruptions >= INTERRUPTIONS_BEFORE_GIVING_UP

    fun shouldTry(crashedOnVersion: Int, failedAt: Long, failedOnVersion: Int, currentVersion: Int, now: Long, firstAttemptThisSession: Boolean = false): Boolean {
        if (crashedOnVersion == currentVersion) return false
        if (firstAttemptThisSession) return true
        if (failedAt > 0 && failedOnVersion == currentVersion && now - failedAt in 0 until RETRY_AFTER_MILLIS) return false
        return true
    }
}
