package com.memoryvault.app.feature_upload

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.repository.MemoryRepository

import com.memoryvault.app.ml.storage.FileProcessingWorker
import androidx.work.WorkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AddNoteUiState(
    val memory: MemoryItem? = null,
    val note: String = "",
    val title: String = "",
    val tags: String = "",
    val isSaving: Boolean = false,
    val saved: Boolean = false,
)

@HiltViewModel
class AddNoteViewModel @Inject constructor(
    private val memoryRepository: MemoryRepository,
    private val workManager: WorkManager,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {


    private val memoryId: String = savedStateHandle["memoryId"] ?: ""

    private val _uiState = MutableStateFlow(AddNoteUiState())
    val uiState: StateFlow<AddNoteUiState> = _uiState.asStateFlow()

    init {
        loadMemory()
    }

    private fun loadMemory() {
        viewModelScope.launch {
            val memory = memoryRepository.getMemoryById(memoryId)
            _uiState.value = _uiState.value.copy(
                memory = memory,
                title = memory?.title ?: "",
                note = memory?.userNote ?: "",
                tags = memory?.tags?.joinToString(", ") ?: "",
            )
        }
    }

    fun onNoteChange(note: String) { _uiState.value = _uiState.value.copy(note = note) }
    fun onTitleChange(title: String) { _uiState.value = _uiState.value.copy(title = title) }
    fun onTagsChange(tags: String) { _uiState.value = _uiState.value.copy(tags = tags) }

    fun save() {
        val current = _uiState.value
        val memory = current.memory ?: return
        viewModelScope.launch {
            _uiState.value = current.copy(isSaving = true)
            val tagsList = current.tags.split(",").map { it.trim() }.filter { it.isNotBlank() }
            // Update memory with note and tags, set status back to PROCESSING
            memoryRepository.updateMemory(
                memory.copy(
                    title = current.title.ifBlank { memory.title },
                    userNote = current.note,
                    tags = tagsList,
                    status = MemoryStatus.PROCESSING,
                ),
            )
            // Re-enqueue file processing so the note gets included in chunks/embeddings
            FileProcessingWorker.enqueue(workManager, memoryId)
            _uiState.value = _uiState.value.copy(isSaving = false, saved = true)
        }
    }


    fun skip() {
        _uiState.value = _uiState.value.copy(saved = true)
    }
}
