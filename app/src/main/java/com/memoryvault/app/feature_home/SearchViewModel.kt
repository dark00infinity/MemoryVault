package com.memoryvault.app.feature_home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.memoryvault.app.core.domain.model.Source
import com.memoryvault.app.core.domain.model.SearchResult
import com.memoryvault.app.core.domain.usecase.SearchMemoriesUseCase
import com.memoryvault.app.ml.rag.LlmService
import com.memoryvault.app.ml.rag.RetrievalPipeline
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val results: List<SearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val isAnswering: Boolean = false,
    val isRetrievingAnswer: Boolean = false,
    val quickAnswer: String = "",
    val answerSources: List<Source> = emptyList(),
    val answerError: String? = null,
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val searchMemoriesUseCase: SearchMemoriesUseCase,
    private val retrievalPipeline: RetrievalPipeline,
    private val llmService: LlmService,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()
    private var searchJob: Job? = null
    private var answerJob: Job? = null
    private var warmedUp = false

    fun onQueryChange(query: String) {
        answerJob?.cancel()
        _uiState.value = _uiState.value.copy(
            query = query,
            isAnswering = false,
            isRetrievingAnswer = false,
            quickAnswer = "",
            answerSources = emptyList(),
            answerError = null,
        )
        if (query.length >= 2) {
            // Start loading the language model while the user is still typing, so the
            // first answer does not also pay the model load time.
            if (!warmedUp) {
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
            _uiState.value = _uiState.value.copy(isSearching = true)
            try {
                val results = searchMemoriesUseCase(query)
                _uiState.value = _uiState.value.copy(results = results, isSearching = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(results = emptyList(), isSearching = false)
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
                )
                llmService.generateStream(prompt).collect { token ->
                    _uiState.value = _uiState.value.copy(
                        quickAnswer = _uiState.value.quickAnswer + token,
                    )
                }
                // The sources were only the closest matches; listing them under a
                // "not found" reply would suggest they contain the answer.
                val notFound = isNotFoundAnswer(_uiState.value.quickAnswer)
                _uiState.value = _uiState.value.copy(
                    isAnswering = false,
                    isRetrievingAnswer = false,
                    answerSources = if (notFound) emptyList() else _uiState.value.answerSources,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isAnswering = false,
                    isRetrievingAnswer = false,
                    answerError = e.message ?: "Unable to answer right now",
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

    companion object {
        /** True when the reply says nothing matched, so its closest-match sources should not be shown. */
        internal fun isNotFoundAnswer(answer: String): Boolean =
            answer.trimStart().let {
                it.startsWith("I couldn't find", ignoreCase = true) ||
                    it.startsWith("Nothing was saved", ignoreCase = true)
            }
    }
}
