package com.memoryvault.app.feature_upload

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.MemoryRepository
import com.memoryvault.app.core.domain.usecase.UploadMemoryUseCase
import com.memoryvault.app.ml.storage.FileProcessingWorker
import androidx.work.WorkManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class UploadUiState(
    val isUploading: Boolean = false,
    val uploadedMemoryId: String? = null,
    val error: UserMessage? = null,
)

@HiltViewModel
class UploadViewModel @Inject constructor(
    private val fileStorageRepository: FileStorageRepository,
    private val memoryRepository: MemoryRepository,
    private val workManager: WorkManager,
) : ViewModel() {


    private val _uiState = MutableStateFlow(UploadUiState())
    val uiState: StateFlow<UploadUiState> = _uiState.asStateFlow()

    fun uploadFile(uri: Uri, filename: String, mimeType: String) {
        // Checked synchronously (before launching) so a second picker result that
        // lands while the first upload's coroutine hasn't yet flipped isUploading
        // can't start a concurrent upload that clobbers the first one's UI state.
        if (_uiState.value.isUploading) return
        if (DatabaseSafety.runningOnRecovery) {
            _uiState.value = UploadUiState(error = UserMessage.RECOVERY_MODE_READ_ONLY)
            return
        }
        viewModelScope.launch {
            _uiState.value = UploadUiState(isUploading = true)
            try {
                val localPath = fileStorageRepository.copyUriToInternal(uri, filename)
                val type = MemoryType.fromMime(mimeType)
                val memory = MemoryItem(
                    filename = filename,
                    title = filename.substringBeforeLast("."),
                    mimeType = mimeType,
                    size = java.io.File(localPath).length(),
                    localPath = localPath,
                    status = MemoryStatus.PROCESSING,
                    type = type,
                )
                val memoryId = memoryRepository.insertMemory(memory)
                // Enqueue background processing via WorkManager — never blocks UI
                FileProcessingWorker.enqueue(workManager, memoryId)
                _uiState.value = UploadUiState(uploadedMemoryId = memoryId)

            } catch (e: Exception) {
                _uiState.value = UploadUiState(error = (e as? UserFacingException)?.kind ?: UserMessage.UPLOAD_FAILED)
            }
        }
    }

    fun resetState() {
        _uiState.value = UploadUiState()
    }
}
