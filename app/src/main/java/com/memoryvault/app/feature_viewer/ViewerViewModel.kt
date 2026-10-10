package com.memoryvault.app.feature_viewer

import android.graphics.BitmapFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.MemoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class ViewerUiState(
    val memory: MemoryItem? = null,
    val isLoading: Boolean = true,
    val imageBytes: ByteArray? = null,
)

@HiltViewModel
class ViewerViewModel @Inject constructor(
    private val memoryRepository: MemoryRepository,
    private val fileStorageRepository: FileStorageRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val memoryId: String = savedStateHandle["memoryId"] ?: ""

    private val _uiState = MutableStateFlow(ViewerUiState())
    val uiState: StateFlow<ViewerUiState> = _uiState.asStateFlow()

    init {
        // Observe live so status transitions (PROCESSING -> READY/ERROR) that happen
        // while this screen is open actually show up instead of freezing on the
        // one-shot snapshot taken when the screen was first opened.
        viewModelScope.launch {
            memoryRepository.observeMemoryById(memoryId).collectLatest { memory ->
                var imageBytes = _uiState.value.imageBytes
                if (imageBytes == null && memory != null &&
                    memory.type == com.memoryvault.app.core.domain.model.MemoryType.IMAGE &&
                    memory.localPath.isNotEmpty()
                ) {
                    imageBytes = withContext(Dispatchers.IO) {
                        runCatching { fileStorageRepository.readFile(memory.localPath) }.getOrNull()
                    }
                }
                _uiState.value = ViewerUiState(memory = memory, isLoading = false, imageBytes = imageBytes)
            }
        }
    }

    fun deleteMemory(onDeleted: () -> Unit) {
        viewModelScope.launch {
            val memory = _uiState.value.memory ?: return@launch
            memoryRepository.deleteMemory(memory.id)
            onDeleted()
        }
    }
}
