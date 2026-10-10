package com.memoryvault.app.core.data.repository

import com.memoryvault.app.core.data.room.ModelDao
import com.memoryvault.app.core.data.room.toDomain
import com.memoryvault.app.core.data.room.toEntity
import com.memoryvault.app.core.domain.model.ModelInfo
import com.memoryvault.app.core.domain.model.ModelKind
import com.memoryvault.app.core.domain.model.ModelStatus
import com.memoryvault.app.core.domain.repository.ModelRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ModelRepositoryImpl @Inject constructor(
    private val modelDao: ModelDao,
) : ModelRepository {

    override fun getModels(): Flow<List<ModelInfo>> =
        modelDao.getModels().map { list -> list.map { it.toDomain() } }

    override suspend fun getActiveModel(kind: ModelKind): ModelInfo? = withContext(Dispatchers.IO) {
        modelDao.getActiveModel(kind.name)?.toDomain()
    }

    override suspend fun setActiveModel(modelId: String, kind: ModelKind) = withContext(Dispatchers.IO) {
        modelDao.setActiveModel(modelId, kind.name)
    }

    override suspend fun updateModel(model: ModelInfo) = withContext(Dispatchers.IO) {
        modelDao.insertModel(model.toEntity())
    }

    override suspend fun getModelById(id: String): ModelInfo? = withContext(Dispatchers.IO) {
        modelDao.getModelById(id)?.toDomain()
    }

    override fun getAvailableModels(): List<ModelInfo> = ModelCatalog.CATALOG
}

object ModelCatalog {
    const val GEMMA_ID = "gemma-4-e2b-it-q4km"

    val GEMMA = ModelInfo(
        id = GEMMA_ID,
        name = "On-device AI (Gemma 4 E2B)",
        description = "Answers your questions from your own memories, fully offline once downloaded.",
        ramRequirement = "6 GB RAM recommended",
        sizeBytes = 3_106_738_272L,
        downloadUrl = "https://huggingface.co/unsloth/gemma-4-E2B-it-GGUF/resolve/main/gemma-4-E2B-it-Q4_K_M.gguf",
        expectedSha256 = "740185b21d22ceb83a11c3aa62ad5842ef32c70f6096d756bbee85a1e4ec34b8",
    )

    val CATALOG = listOf(GEMMA)
}
