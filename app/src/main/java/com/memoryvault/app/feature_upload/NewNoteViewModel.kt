package com.memoryvault.app.feature_upload

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.common.util.TempFiles
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryOrigin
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class NewNoteUiState(
    val title: String = "",
    val text: String = "",
    val isSaving: Boolean = false,
    val savedId: String? = null,
    val error: UserMessage? = null,
) {
    val canSave: Boolean get() = text.isNotBlank() && !isSaving
}

/** A note the person types: kept as a small text file in the encrypted vault, and read like any other item. */
@HiltViewModel
class NewNoteViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fileStorage: FileStorageRepository,
    private val memoryRepository: MemoryRepository,
    private val workManager: WorkManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(NewNoteUiState())
    val uiState: StateFlow<NewNoteUiState> = _uiState.asStateFlow()

    fun onTitleChange(title: String) { _uiState.value = _uiState.value.copy(title = title) }

    fun onTextChange(text: String) { _uiState.value = _uiState.value.copy(text = text) }

    fun save() {
        val current = _uiState.value
        if (!current.canSave) return
        if (DatabaseSafety.runningOnRecovery) {
            _uiState.value = current.copy(error = UserMessage.RECOVERY_MODE_READ_ONLY)
            return
        }
        _uiState.value = current.copy(isSaving = true, error = null)
        viewModelScope.launch {
            try {
                val stamp = SimpleDateFormat("d MMM yyyy HH.mm", Locale.getDefault()).format(Date())
                val filename = "Note $stamp.txt"
                val temp = withContext(Dispatchers.IO) { File.createTempFile(TempFiles.SHARED_PREFIX, ".txt", context.cacheDir).apply { writeText(current.text.trim()) } }
                val stored = try {
                    fileStorage.copyUriToInternal(Uri.fromFile(temp), filename)
                } finally {
                    temp.delete()
                }
                val title = current.title.trim().ifEmpty { current.text.lineSequence().first { it.isNotBlank() }.trim().take(TITLE_CHARS) }
                val memory = MemoryItem(
                    filename = filename,
                    title = title,
                    mimeType = "text/plain",
                    size = File(stored).length(),
                    localPath = stored,
                    status = MemoryStatus.PROCESSING,
                    type = MemoryType.TEXT,
                    origin = MemoryOrigin.NOTE,
                )
                try {
                    memoryRepository.insertMemory(memory)
                } catch (e: Exception) {
                    fileStorage.deleteFile(stored)
                    throw e
                }
                FileProcessingWorker.enqueue(workManager, memory.id)
                _uiState.value = _uiState.value.copy(isSaving = false, savedId = memory.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isSaving = false, error = UserMessage.UPLOAD_FAILED)
            }
        }
    }

    private companion object {
        const val TITLE_CHARS = 60
    }
}
