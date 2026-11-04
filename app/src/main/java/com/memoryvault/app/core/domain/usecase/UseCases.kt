package com.memoryvault.app.core.domain.usecase

import android.net.Uri
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.SearchResult
import com.memoryvault.app.core.domain.repository.MemoryRepository
import com.memoryvault.app.ml.rag.AnswerRequest
import com.memoryvault.app.ml.rag.RetrievalPipeline
import com.memoryvault.app.ml.rag.LlmService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject

class UploadMemoryUseCase @Inject constructor(
    private val memoryRepository: MemoryRepository,
) {
    suspend operator fun invoke(memory: MemoryItem): String {
        return memoryRepository.insertMemory(memory)
    }
}

class SearchMemoriesUseCase @Inject constructor(
    private val memoryRepository: MemoryRepository,
) {
    suspend operator fun invoke(query: String): List<SearchResult> {
        return memoryRepository.searchMemories(query)
    }
}

class AskQuestionUseCase @Inject constructor(
    private val retrievalPipeline: RetrievalPipeline,
    private val llmService: LlmService,
) {
    operator fun invoke(question: String): Flow<AskEvent> = flow {
        emit(AskEvent.Retrieving)
        val retrievalResult = retrievalPipeline.retrieve(question)
        emit(AskEvent.Generating)
        // Add only the user message now — assistant message is added when response is complete
        val fullPrompt = retrievalResult.augmentedPrompt.ifBlank {
            retrievalPipeline.buildPrompt(question, emptyList(), emptyList())
        }
        val response = StringBuilder()
        llmService.generateStream(AnswerRequest(fullPrompt, question, retrievalResult.chunks, retrievalResult.listing, retrievalResult.several, retrievalResult.itemNames, retrievalResult.datesChecked, retrievalResult.highlightWords, retrievalResult.evidence, retrievalResult.pointers)).collect { token ->
            response.append(token)
            emit(AskEvent.Token(token))
        }
        // Add the complete assistant message with sources
        emit(AskEvent.Done(response.toString(), retrievalResult.sources))
    }

}

sealed class AskEvent {
    data object Retrieving : AskEvent()
    data object Generating : AskEvent()
    data class Token(val text: String) : AskEvent()
    data class Done(val answer: String, val sources: List<com.memoryvault.app.core.domain.model.Source>) : AskEvent()
}
