package com.memoryvault.app.ml.rag

import android.content.Context
import android.util.Log
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import com.arm.aichat.isModelLoaded
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.domain.repository.ModelRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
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
 * When a real model is loaded it delegates to the on-device llama.cpp engine.
 * Otherwise falls back to a context-based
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
    private var stopRequested = false

    // Serialises native calls: the Search quick-answer and the chat flow share one engine.
    // stopGeneration() deliberately does NOT take this lock so it can interrupt a running call.
    private val engineMutex = Mutex()

    // On-device llama.cpp engine (official Android example library, com.arm.aichat).
    private val engine: InferenceEngine by lazy { AiChat.getInferenceEngine(context) }

    override fun generateStream(prompt: String): Flow<String> = flow {
        stopRequested = false
        ensureModelLoaded()
        if (isLoaded) {
            engineMutex.withLock {
                generateWithModel(prompt, ANSWER_TOKENS).collect { token ->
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
    }

    override suspend fun isModelLoaded(): Boolean = engine.state.value.isModelLoaded

    override suspend fun loadModel(path: String): Boolean = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            isLoaded = false
            if (!java.io.File(path).exists()) return@withLock false
            try {
                if (engine.state.value.isModelLoaded) engine.cleanUp()
                // The native library initialises asynchronously after the engine is created.
                engine.state.first { it is InferenceEngine.State.Initialized || it is InferenceEngine.State.Error }
                if (engine.state.value is InferenceEngine.State.Error) engine.cleanUp()
                engine.loadModel(path)
                isLoaded = true
            } catch (e: Exception) {
                Log.e(TAG, "Model load failed", e)
                runCatching { engine.cleanUp() }
            }
            isLoaded
        }
    }

    suspend fun unloadModel() = withContext(Dispatchers.IO) {
        engineMutex.withLock {
            if (engine.state.value.isModelLoaded) runCatching { engine.cleanUp() }
            isLoaded = false
        }
    }

    override fun stopGeneration() {
        stopRequested = true
        engine.stopGeneration()
    }

    suspend fun ensureModelLoaded(): Boolean = withContext(Dispatchers.IO) {
        if (engine.state.value.isModelLoaded) {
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
     * Streams tokens from the engine. Every call is stateless: setting the system prompt
     * resets the native conversation, so earlier questions never leak into this one.
     * Caller must hold [engineMutex].
     */
    private fun generateWithModel(prompt: String, maxTokens: Int): Flow<String> = flow {
        try {
            engine.setSystemPrompt(SYSTEM_PROMPT)
            engine.sendUserPrompt(prompt.trim(), maxTokens).collect { raw ->
                val txt = raw.replace("<end_of_turn>", "").replace("<eos>", "")
                if (txt.isNotEmpty()) emit(txt)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Generation failed", e)
            runCatching { engine.cleanUp() }
            isLoaded = false
            emit("\n[Model execution failed: ${e.message}]")
        }
    }

    override suspend fun generateExpansion(query: String): List<String> = withContext(Dispatchers.IO) {
        if (!isLoaded) return@withContext emptyList()

        val prompt = """
            Extract 1 or 2 core entity keywords from the question to search in a database.
            Focus ONLY on specific names, places, and subjects (e.g., "Deepak", "hotel", "Ixigo").
            Do NOT include adjectives like "good", "bad", "best".
            Return ONLY the keywords separated by newlines. Do not add numbers, bullets, or explanations.
            Question: $query
        """.trimIndent()

        val response = StringBuilder()
        try {
            engineMutex.withLock {
                generateWithModel(prompt, EXPANSION_TOKENS).collect { response.append(it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Query expansion failed", e)
        }

        response.toString().trim().lines()
            .map { it.replace(Regex("^\\d+\\.\\s*"), "").removePrefix("- ").removePrefix("* ").trim() }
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

    private companion object {
        const val TAG = "LlmService"
        const val ANSWER_TOKENS = 1024
        const val EXPANSION_TOKENS = 64
        const val SYSTEM_PROMPT =
            "You are MemoryVault, a private assistant that answers only from the user's saved memories."
    }
}
