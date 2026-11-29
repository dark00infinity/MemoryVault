package com.memoryvault.app.core.domain.usecase

import com.memoryvault.app.core.domain.model.SearchResult
import com.memoryvault.app.core.domain.repository.MemoryRepository
import javax.inject.Inject

class SearchMemoriesUseCase @Inject constructor(
    private val memoryRepository: MemoryRepository,
) {
    suspend operator fun invoke(query: String): List<SearchResult> {
        return memoryRepository.searchMemories(query)
    }
}
