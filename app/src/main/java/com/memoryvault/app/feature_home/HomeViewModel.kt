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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.memoryvault.app.ml.model.AiModelState
import com.memoryvault.app.ml.rag.LlmService
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val memoryRepository: MemoryRepository,
    private val aiModelManager: AiModelManager,
    private val llmService: LlmService,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ViewModel() {

    init {
        viewModelScope.launch {
            aiModelManager.state.first { it == AiModelState.Ready }
            llmService.prepareModel()
        }
    }

    /** True when the earlier vault was set aside as unreadable and the person has not yet chosen to start a new one. */
    val canStartNewVault: Boolean
        get() = com.memoryvault.app.core.data.room.DatabaseSafety.runningOnRecovery &&
            com.memoryvault.app.core.data.room.DatabaseSafety.unacknowledgedCopies(context, com.memoryvault.app.core.data.room.MemoryVaultDatabase.DATABASE_NAME).isNotEmpty()

    /** The person chose a new vault: the copies are kept, the app starts again and opens an empty one. */
    fun startNewVault() {
        com.memoryvault.app.core.data.room.DatabaseSafety.acknowledgeCopies(context, com.memoryvault.app.core.data.room.MemoryVaultDatabase.DATABASE_NAME)
        com.memoryvault.app.core.common.util.AppRestart.now(context)
    }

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

    /** Null until the library has been read, so a returning person never sees the new-person welcome first. */
    val memoryCount: StateFlow<Int?> = memoryRepository.getMemoryCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}
