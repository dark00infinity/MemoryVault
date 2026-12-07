package com.memoryvault.app.feature_home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.memoryvault.app.core.data.room.FactDao
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.repository.MemoryRepository
import com.memoryvault.app.ml.model.AiModelManager
import com.memoryvault.app.ml.model.AiModelState
import com.memoryvault.app.ml.rag.LlmService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class UpcomingFactItem(
    val memoryId: String,
    val title: String,
    val docType: String,
    val role: String,
    val valueText: String,
    val dateMillis: Long,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val memoryRepository: MemoryRepository,
    private val aiModelManager: AiModelManager,
    private val llmService: LlmService,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val factDao: FactDao? = null,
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

    /** The kinds of document the ledger holds, so the suggested questions fit what the person has saved. */
    val factDocTypes: StateFlow<Set<String>> = (factDao?.observeDocTypes()?.map { it.toSet() } ?: flowOf(emptySet()))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    /** Upcoming or recently due dated facts from the bitemporal ledger (bills due, policies expiring, travel). */
    val upcomingFacts: StateFlow<List<UpcomingFactItem>> = if (factDao == null) {
        flowOf(emptyList())
    } else {
        combine(factDao.observeUpcomingTimedFacts(), memoryRepository.getAllMemories()) { facts, memories ->
            val now = System.currentTimeMillis()
            val windowStart = now - 3L * 24 * 60 * 60 * 1000
            val windowEnd = now + 45L * 24 * 60 * 60 * 1000
            val byId = memories.associateBy { it.id }
            facts.asSequence()
                .filter { f -> (f.normalized ?: 0L) in windowStart..windowEnd }
                .distinctBy { f -> "${f.memoryId}:${f.role}" }
                .mapNotNull { f ->
                    val mem = byId[f.memoryId] ?: return@mapNotNull null
                    UpcomingFactItem(
                        memoryId = f.memoryId,
                        title = mem.title.ifBlank { mem.filename },
                        docType = f.docType,
                        role = f.role,
                        valueText = f.valueText,
                        dateMillis = f.normalized!!,
                    )
                }
                .take(4)
                .toList()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}
