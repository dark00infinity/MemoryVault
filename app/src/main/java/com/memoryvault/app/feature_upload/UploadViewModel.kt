package com.memoryvault.app.feature_upload

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.MemoryRepository
import com.memoryvault.app.ml.storage.FileProcessingWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class UploadUiState(
    val isUploading: Boolean = false,
    val uploadedMemoryId: String? = null,
    val error: UserMessage? = null,
)

@HiltViewModel
class UploadViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fileStorageRepository: FileStorageRepository,
    private val memoryRepository: MemoryRepository,
    private val workManager: WorkManager,
) : ViewModel() {


    private val _uiState = MutableStateFlow(UploadUiState())
    val uiState: StateFlow<UploadUiState> = _uiState.asStateFlow()

    fun uploadFile(uri: Uri, filename: String = "", mimeType: String = "", capturedDate: Long = 0L) {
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
                val (resolvedName, resolvedMime, resolvedCapture) = withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    val name = filename.ifBlank { queryFilename(uri) }
                    val mime = mimeType.ifBlank { runCatching { resolver.getType(uri) }.getOrNull() ?: "*/*" }
                    val captured = capturedDate.takeIf { it > 0L }
                        ?: CaptureDates.resolve(resolver, uri, mime, name)
                    Triple(name, mime, captured)
                }
                val localPath = fileStorageRepository.copyUriToInternal(uri, resolvedName)
                val type = MemoryType.fromMime(resolvedMime)
                val now = System.currentTimeMillis()
                val memory = MemoryItem(
                    filename = resolvedName,
                    title = resolvedName.substringBeforeLast("."),
                    mimeType = resolvedMime,
                    size = withContext(Dispatchers.IO) { java.io.File(localPath).length() },
                    localPath = localPath,
                    status = MemoryStatus.PROCESSING,
                    type = type,
                    uploadDate = now,
                    capturedDate = resolvedCapture.takeIf { it > 0L } ?: now,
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

    private fun queryFilename(uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return name?.takeIf { it.isNotBlank() } ?: "file_${System.currentTimeMillis()}"
    }

    fun resetState() {
        _uiState.value = UploadUiState()
    }
}
