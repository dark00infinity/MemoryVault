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
) : ViewModel() {

    val aiModelState = aiModelManager.state
    val aiModelSizeBytes: Long get() = aiModelManager.sizeBytes

    fun downloadAiModel() = aiModelManager.download()

    val recentMemories: StateFlow<List<MemoryItem>> = memoryRepository.getRecentMemories(20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memoryCount: StateFlow<Int> = memoryRepository.getMemoryCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
}
