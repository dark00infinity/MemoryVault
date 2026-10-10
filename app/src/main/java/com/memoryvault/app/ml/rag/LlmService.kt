package com.memoryvault.app.ml.rag

import android.content.Context
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.domain.repository.ModelRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * LLM inference abstraction. Supports streaming token generation.
 * When a real model is loaded via MediaPipe/LiteRT, it delegates to the
 * MediaPipe LLM Inference API. Otherwise falls back to a context-based
 * extraction that returns relevant snippets from the retrieved context.
 */
interface LlmProvider {
    fun generateStream(prompt: String): Flow<String>
    suspend fun generateExpansion(query: String): List<String>
    suspend fun isModelLoaded(): Boolean
    suspend fun loadModel(path: String): Boolean
    fun stopGeneration()
}

@Singleton
class LlmService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelRepository: ModelRepository,
    private val settingsDataStore: SettingsDataStore,
) : LlmProvider {

    @Volatile
    private var isLoaded = false

    @Volatile
    private var isGenerating = false

    @Volatile
    private var stopRequested = false

    // Set only around loadModel()'s engine.unload()/engine.load() calls, so
    // stopGeneration() can skip the native stop call during that narrow window
    // instead of racing a concurrent load/unload on the same native engine.
    @Volatile
    private var isLoadingModel = false

    // Guards the GGMLEngine singleton against concurrent native calls — e.g. the
    // Search quick-answer and the full chat flow both go through this service.
    // stopGeneration() deliberately does NOT take this lock: it must be able to
    // interrupt a call already holding it.
    private val engineMutex = Mutex()

    override fun generateStream(prompt: String): Flow<String> = flow {
        isGenerating = true
        stopRequested = false
        try {
            ensureModelLoaded()
            if (isLoaded) {
                engineMutex.withLock {
                    generateWithModel(prompt).collect { token ->
                        if (stopRequested) return@collect
                        emit(token)
                    }
                }
            } else {
                extractAnswerFromPrompt(prompt).collect { token ->
                    if (stopRequested) return@collect
                    emit(token)
                }
            }
        } finally {
            isGenerating = false
        }
    }

    // The GGUF Engine for on-device inference
    private val engine = com.dark.gguf_lib.GGMLEngine()

    override suspend fun isModelLoaded(): Boolean = engine.isLoaded

    override suspend fun loadModel(path: String): Boolean = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            isLoadingModel = true
            try {
                if (engine.isLoaded) {
                    engine.unload()
                }
                val file = java.io.File(path)
                if (!file.exists()) {
                    isLoaded = false
                    return@withLock false
                }

                isLoaded = try {
                    val success = engine.load(
                        path = path,
                        contextSize = 2048,
                        threads = 4,
                        flashAttn = true,
                        cacheTypeK = "q8_0",
                        cacheTypeV = "q8_0"
                    )
                    if (success) {
                        try {
                            engine.setSampling(
                                temperature = 0.1f,
                                topK = 40,
                                topP = 0.9f,
                                minP = 0.05f,
                                mirostat = 0,
                                mirostatTau = 5.0f,
                                mirostatEta = 0.1f,
                                seed = -1
                            )
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                    success
                } catch (e: Exception) {
                    e.printStackTrace()
                    false
                }
                isLoaded
            } finally {
                isLoadingModel = false
            }
        }
    }

    suspend fun unloadModel() = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            if (engine.isLoaded) engine.unload()
            isLoaded = false
        }
    }

    override fun stopGeneration() {
        stopRequested = true
        // Skip the native call while a load/unload is in flight — calling
        // engine.stopGeneration() concurrently with engine.load()/unload() is the
        // exact race this guard exists to avoid. stopRequested is still set, so
        // the cooperative flow cancellation still takes effect once loading finishes.
        if (!isLoadingModel) {
            engine.stopGeneration()
        }
    }

    suspend fun ensureModelLoaded(): Boolean = withContext(Dispatchers.IO) {
        if (engine.isLoaded) {
            isLoaded = true
            return@withContext true
        }
        val activeModelId = settingsDataStore.activeModelId.first() ?: return@withContext false
        val model = modelRepository.getModelById(activeModelId) ?: return@withContext false
        if (model.localPath.isNotEmpty()) {
            isLoaded = loadModel(model.localPath)
        }
        isLoaded
    }

    /**
     * When a real LLM is loaded, this streams tokens from the GGUF Engine.
     */
    private fun generateWithModel(prompt: String): Flow<String> = flow {
        try {
            var stopFound = false
            
            // Format prompt into a chat template JSON array
            val messagesJson = """[{"role": "user", "content": ${org.json.JSONObject.quote(prompt.trim())}}]"""
            
            engine.generateMultiTurnFlow(messagesJson, 1024).collect { event ->
                if (stopFound) return@collect
                
                when (event) {
                    is com.dark.gguf_lib.models.GenerationEvent.Token -> {
                        var txt = event.text
                        if (txt.contains("<end_of_turn>") || txt.contains("<eos>") || txt.contains("</end_of_turn>")) {
                            stopFound = true
                            engine.stopGeneration()
                            txt = txt.replace("<end_of_turn>", "")
                                     .replace("</end_of_turn>", "")
                                     .replace("<eos>", "")
                        }
                        if (txt.isNotEmpty()) {
                            emit(txt)
                        }
                    }
                    is com.dark.gguf_lib.models.GenerationEvent.Error -> {
                        emit("\n[Error: ${event.message}]")
                    }
                    else -> {} // Ignore Done, Metrics, etc. for now
                }
            }
        } catch (e: Exception) {
            emit("\n[Model execution failed: ${e.message}]")
        }
    }

    override suspend fun generateExpansion(query: String): List<String> = withContext(Dispatchers.IO) {
        if (!isLoaded) return@withContext emptyList()
        
        val prompt = """
            You are an expert search assistant.
            Extract 1 or 2 core entity keywords from the question to search in a database.
            Focus ONLY on specific names, places, and subjects (e.g., "Deepak", "hotel", "Ixigo"). 
            Do NOT include adjectives like "good", "bad", "best".
            Return ONLY the keywords separated by newlines. Do not add numbers, bullets, or explanations.
            Question: $query
        """.trimIndent()
        
        val messagesJson = """[{"role": "user", "content": ${org.json.JSONObject.quote(prompt)}}]"""
        val response = StringBuilder()
        var stopFound = false

        try {
            engineMutex.withLock {
                engine.generateMultiTurnFlow(messagesJson, 256).collect { event ->
                    if (stopFound) return@collect
                    if (event is com.dark.gguf_lib.models.GenerationEvent.Token) {
                        var txt = event.text
                        if (txt.contains("<end_of_turn>") || txt.contains("<eos>") || txt.contains("</end_of_turn>")) {
                            stopFound = true
                            engine.stopGeneration()
                            txt = txt.replace("<end_of_turn>", "").replace("</end_of_turn>", "").replace("<eos>", "")
                        }
                        response.append(txt)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        
        val lines = response.toString().trim().lines()
        return@withContext lines.map { it.replace(Regex("^\\d+\\.\\s*"), "").removePrefix("- ").removePrefix("* ").trim() }
            .filter { it.isNotBlank() }
    }

    /**
     * Context-based answer extraction fallback. Parses the <context> and
     * <user_notes> blocks from the prompt and constructs a relevant answer
     * using the retrieved information. This ensures the app is functional
     * even before a model is downloaded.
     */
    private fun extractAnswerFromPrompt(prompt: String): Flow<String> = flow {
        val contextBlock = extractBlock(prompt, "<context>", "</context>")
        val notesBlock = extractBlock(prompt, "<user_notes>", "</user_notes>")
        val question = extractQuestion(prompt)

        val answer = buildString {
            if (contextBlock.isBlank() && notesBlock.isBlank()) {
                append("I couldn't find this information in your stored memories.")
            } else {
                val relevantSnippet = findRelevantSnippet(contextBlock, notesBlock, question)
                if (relevantSnippet != null) {
                    append("According to your stored memory, ")
                    append(relevantSnippet)
                } else {
                    append("I couldn't find this information in your stored memories.")
                }
            }
        }
        // Stream word by word for a typing effect
        val words = answer.split(" ")
        words.forEachIndexed { index, word ->
            if (index == 0) emit(word) else emit(" $word")
        }
    }

    private fun extractBlock(text: String, startTag: String, endTag: String): String {
        val startIdx = text.indexOf(startTag)
        if (startIdx < 0) return ""
        val contentStart = startIdx + startTag.length
        val endIdx = text.indexOf(endTag, contentStart)
        if (endIdx < 0) return ""
        return text.substring(contentStart, endIdx).trim()
    }

    private fun extractQuestion(prompt: String): String {
        val marker = "Question: "
        val idx = prompt.lastIndexOf(marker)
        if (idx < 0) return ""
        var questionPart = prompt.substring(idx + marker.length)
        val endIdx = questionPart.indexOf("<end_of_turn>")
        if (endIdx >= 0) {
            questionPart = questionPart.substring(0, endIdx)
        }
        return questionPart.trim()
    }

    private fun findRelevantSnippet(context: String, notes: String, question: String): String? {
        val questionWords = question.lowercase()
            .split(Regex("\\s+"))
            .filter { it.length > 2 }
            .toSet()

        // Check notes first — user notes are high-signal
        if (notes.isNotBlank()) {
            val noteLines = notes.lines().filter { it.startsWith("- ") }
            for (line in noteLines) {
                val content = line.removePrefix("- ").lowercase()
                val matchCount = questionWords.count { word -> content.contains(word) }
                if (matchCount > 0) {
                    return line.removePrefix("- ").substringAfter(": ").ifBlank { line.removePrefix("- ") }
                }
            }
        }

        // Check context chunks
        if (context.isNotBlank()) {
            val chunks = context.split(Regex("\\[\\d+\\]"))
            var bestChunk: String? = null
            var bestScore = 0
            for (chunk in chunks) {
                val lower = chunk.lowercase()
                val score = questionWords.count { word -> lower.contains(word) }
                if (score > bestScore) {
                    bestScore = score
                    bestChunk = chunk.trim().take(300)
                }
            }
            if (bestChunk != null && bestScore > 0) return bestChunk
        }
        return null
    }
}
