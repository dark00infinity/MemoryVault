package com.memoryvault.app.feature_home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.repository.MemoryRepository
import com.memoryvault.app.ml.model.AiModelManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val memoryRepository: MemoryRepository,
    private val aiModelManager: AiModelManager,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ViewModel() {

    /** True when the saved items could not be upgraded for this version and are being kept safe, untouched. */
    val databaseProblem: Boolean get() = com.memoryvault.app.core.data.room.DatabaseSafety.lastFailure(context) != null

    val aiModelState = aiModelManager.state
    val aiModelSizeBytes: Long get() = aiModelManager.sizeBytes

    fun downloadAiModel() = aiModelManager.download()

    val aiModelOptions = aiModelManager.options

    fun cancelAiDownload() = aiModelManager.cancelDownload()

    fun useMobileDataNow() = aiModelManager.useMobileDataNow()

    fun useGeneralModelFile() = aiModelManager.useGeneralFile()

    fun useSearchOnly() = aiModelManager.useSearchOnly()

    val recentMemories: StateFlow<List<MemoryItem>> = memoryRepository.getRecentMemories(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memoryCount: StateFlow<Int> = memoryRepository.getMemoryCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
}
