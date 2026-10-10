package com.memoryvault.app.feature_settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.memoryvault.app.core.domain.model.IndexedFolder
import com.memoryvault.app.core.domain.repository.IndexedFolderRepository
import com.memoryvault.app.ml.storage.FolderScanWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class IndexedFoldersViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val indexedFolderRepository: IndexedFolderRepository,
    private val workManager: WorkManager,
) : ViewModel() {

    val folders: StateFlow<List<IndexedFolder>> = indexedFolderRepository.getFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addFolder(uri: Uri) {
        val granted = runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }.isSuccess
        if (!granted) return
        val displayName = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, uri)
            ?.name ?: uri.lastPathSegment ?: uri.toString()
        viewModelScope.launch {
            indexedFolderRepository.addFolder(
                IndexedFolder(uri = uri.toString(), displayName = displayName),
            )
            FolderScanWorker.enqueueNow(workManager)
        }
    }

    fun removeFolder(folder: IndexedFolder) {
        viewModelScope.launch {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(folder.uri),
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            indexedFolderRepository.removeFolder(folder.uri)
        }
    }

    fun scanNow() {
        FolderScanWorker.enqueueNow(workManager)
    }
}
