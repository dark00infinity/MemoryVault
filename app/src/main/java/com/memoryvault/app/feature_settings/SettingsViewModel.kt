package com.memoryvault.app.feature_settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.memoryvault.app.core.common.theme.ThemeMode
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.domain.repository.MemoryRepository
import com.memoryvault.app.ml.model.AiModelManager
import com.memoryvault.app.ml.model.EmbeddingModelCatalog
import com.memoryvault.app.ml.model.EmbeddingModelManager
import com.memoryvault.app.ml.rag.LlmService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsDataStore: SettingsDataStore,
    private val memoryRepository: MemoryRepository,
    private val aiModelManager: AiModelManager,
    private val embeddingModelManager: EmbeddingModelManager,
    private val llmService: LlmService,
    private val ocrService: com.memoryvault.app.ml.ocr.OcrService,
    private val answerReports: com.memoryvault.app.core.data.AnswerReports,
) : ViewModel() {

    /** How many answer reports are waiting on the phone. */
    val reportCount: StateFlow<Int> = answerReports.count.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** The reports as text for the person to read before they send it; null when there are none. */
    suspend fun reportSummary(): String? = answerReports.summary()

    fun clearReports() {
        viewModelScope.launch { answerReports.clear() }
    }

    private val _readsDevanagari = kotlinx.coroutines.flow.MutableStateFlow(ocrService.readsDevanagari())

    /** Whether Hindi and other Devanagari text is read from photos and scans (applies to items added from now on). */
    val readsDevanagari: StateFlow<Boolean> = _readsDevanagari

    fun setReadsDevanagari(on: Boolean) {
        ocrService.setReadsDevanagari(on)
        _readsDevanagari.value = on
    }

    val themeMode: StateFlow<ThemeMode> = settingsDataStore.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ThemeMode.SYSTEM)

    val biometricEnabled: StateFlow<Boolean> = settingsDataStore.biometricEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val hideScreen: StateFlow<Boolean> = settingsDataStore.hideScreen
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val aiModelState = aiModelManager.state
    val aiModelSizeBytes: Long get() = aiModelManager.sizeBytes

    val searchModelState = embeddingModelManager.state
    val searchModelSizeBytes: Long = EmbeddingModelCatalog.SIZE_BYTES

    /** (items searchable by meaning, all items) while the saved items are being re-indexed. */
    val reindexProgress: StateFlow<Pair<Int, Int>> = embeddingModelManager.reindexProgress
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0 to 0)

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsDataStore.setThemeMode(mode) }
    }

    fun setHideScreen(hide: Boolean) {
        viewModelScope.launch { settingsDataStore.setHideScreen(hide) }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setBiometricEnabled(enabled) }
    }

    fun downloadAiModel() = aiModelManager.download()

    fun downloadSearchModel() = embeddingModelManager.downloadNow()

    fun removeAiModel() = aiModelManager.delete()

    /** The next answer tries the phone's GPU again, even if it failed before (for example after a system update). */
    fun retryGpu() {
        viewModelScope.launch { llmService.retryGpu() }
    }

    fun deleteAllMemories() {
        viewModelScope.launch { memoryRepository.deleteAllMemories() }
    }
}
