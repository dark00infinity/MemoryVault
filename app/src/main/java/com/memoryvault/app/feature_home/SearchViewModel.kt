package com.memoryvault.app.feature_home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.domain.model.Source
import com.memoryvault.app.core.domain.model.SearchResult
import com.memoryvault.app.core.domain.usecase.SearchMemoriesUseCase
import com.memoryvault.app.ml.rag.AnswerRequest
import com.memoryvault.app.ml.rag.LlmService
import com.memoryvault.app.ml.rag.RetrievalPipeline
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val results: List<SearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val searchFailed: Boolean = false,
    val isAnswering: Boolean = false,
    val isRetrievingAnswer: Boolean = false,
    val quickAnswer: String = "",
    val answerSources: List<Source> = emptyList(),
    val highlightWords: List<String> = emptyList(),
    val answerError: UserMessage? = null,
    /** How far the app stands behind the answer; null unless the levels are switched on. */
    val answerLevel: com.memoryvault.app.ml.rag.AnswerLevel? = null,
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val searchMemoriesUseCase: SearchMemoriesUseCase,
    private val retrievalPipeline: RetrievalPipeline,
    private val llmService: LlmService,
    private val answerReports: com.memoryvault.app.core.data.AnswerReports,
) : ViewModel() {

    /** Keeps the question, the answer shown and which items stood behind it, so the person can report it. */
    fun reportAnswer(reason: com.memoryvault.app.core.data.ReportReason, note: String) {
        val state = _uiState.value
        if (state.quickAnswer.isBlank()) return
        viewModelScope.launch {
            answerReports.save(state.query, state.quickAnswer, state.answerSources.map { it.fileId }, reason, note)
        }
    }

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()
    private var searchJob: Job? = null
    private var answerJob: Job? = null
    private var warmedUp = false

    /**
     * How long typing must pause before a search runs. Each search embeds the text, about a second
     * of CPU on a phone, so searching on every keystroke would queue up work that is thrown away.
     */
    internal var searchDelayMs = SEARCH_PAUSE_MS

    fun onQueryChange(query: String) {
        answerJob?.cancel()
        _uiState.value = _uiState.value.copy(
            query = query,
            isAnswering = false,
            isRetrievingAnswer = false,
            quickAnswer = "",
            answerSources = emptyList(),
            answerError = null,
            searchFailed = false,
        )
        if (query.length >= 2) {
            // Start loading the language model while the user is still typing, so the
            // first answer does not also pay the model load time.
            if (!warmedUp && llmService.keepsModelWarm()) {
                warmedUp = true
                viewModelScope.launch { llmService.ensureModelLoaded() }
            }
            search(query)
        } else {
            searchJob?.cancel()
            _uiState.value = _uiState.value.copy(results = emptyList(), isSearching = false)
        }
    }

    fun search(query: String) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSearching = true, searchFailed = false)
            if (searchDelayMs > 0) delay(searchDelayMs)
            try {
                val results = searchMemoriesUseCase(query)
                _uiState.value = _uiState.value.copy(results = results, isSearching = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(results = emptyList(), isSearching = false, searchFailed = true)
            }
        }
    }

    fun askCurrentQuestion() {
        val question = _uiState.value.query.trim()
        if (question.isBlank() || _uiState.value.isAnswering) return
        answerJob?.cancel()
        answerJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isAnswering = true,
                isRetrievingAnswer = true,
                quickAnswer = "",
                answerSources = emptyList(),
                answerError = null,
                answerLevel = null,
            )
            try {
                llmService.ensureModelLoaded()
                val retrievalResult = retrievalPipeline.retrieve(question)
                val prompt = retrievalResult.augmentedPrompt.ifBlank {
                    retrievalPipeline.buildPrompt(question, emptyList(), emptyList())
                }
                _uiState.value = _uiState.value.copy(
                    isRetrievingAnswer = false,
                    answerSources = retrievalResult.sources,
                    highlightWords = retrievalResult.highlightWords,
                )
                llmService.generateStream(AnswerRequest(prompt, question, retrievalResult.chunks, retrievalResult.listing, retrievalResult.several, retrievalResult.itemNames, retrievalResult.datesChecked, retrievalResult.highlightWords, retrievalResult.evidence)).collect { token ->
                    _uiState.value = _uiState.value.copy(
                        quickAnswer = _uiState.value.quickAnswer + token,
                    )
                }
                // The sources were only the closest matches; listing them under a
                // "not found" reply would suggest they contain the answer.
                val notFound = _uiState.value.quickAnswer == llmService.notFoundMessage
                val level = if (llmService.answerLevels && retrievalResult.listing == null && !retrievalResult.several && !notFound) {
                    val slot = llmService.askedSlot(question)
                    retrievalPipeline.answerLevel(slot, _uiState.value.quickAnswer, retrievalResult.evidence, refused = false)
                } else {
                    null
                }
                _uiState.value = _uiState.value.copy(
                    isAnswering = false,
                    isRetrievingAnswer = false,
                    answerSources = if (notFound) emptyList() else _uiState.value.answerSources,
                    answerLevel = level,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isAnswering = false,
                    isRetrievingAnswer = false,
                    answerError = UserMessage.ANSWER_FAILED,
                )
            }
        }
    }

    fun clearAnswer() {
        answerJob?.cancel()
        _uiState.value = _uiState.value.copy(
            isAnswering = false,
            isRetrievingAnswer = false,
            quickAnswer = "",
            answerSources = emptyList(),
            answerError = null,
        )
    }

    private companion object {
        const val SEARCH_PAUSE_MS = 350L
    }
}
