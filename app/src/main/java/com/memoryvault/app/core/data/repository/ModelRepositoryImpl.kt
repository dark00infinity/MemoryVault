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
    const val GEMMA_ID = "gemma-4-e2b-it-litertlm"
    const val GEMMA_GPU_ID = "gemma-4-e2b-it-gpu-litertlm"

    /** A file that holds no CPU version of the model: a phone whose GPU cannot run it has to use [GEMMA] instead. */
    fun isGpuOnly(path: String): Boolean = java.io.File(path).name.contains("-gpu", ignoreCase = true)

    /**
     * Gemma 4 E2B packaged for the GPU (about 2 GB): the default. On a Galaxy S24 it copies digits correctly where [GEMMA] on the
     * GPU garbles some (long-document answers 53 -> 64 of 88), but it cannot run on the CPU.
     */
    val GEMMA_GPU = ModelInfo(
        id = GEMMA_GPU_ID,
        name = "On-device AI (Gemma 4 E2B)",
        description = "Answers your questions from your own memories, fully offline once downloaded.",
        ramRequirement = "6 GB RAM recommended",
        sizeBytes = 2_008_432_640L,
        // Pinned like GEMMA below. Checked by HEAD request on 6 November 2026: at this commit the file has this size and this
        // SHA-256 (X-Linked-Size, X-Linked-ETag), ranged requests work, and the SHA-256 of the downloaded file is the same.
        downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/ec14a83775e46685aad47bff6bbb647f6c3d1c4f/gemma-4-E2B-it-gpu.litertlm",
        expectedSha256 = "a53a59001894c58e6bdb5b9b227709f91a2e3e556baa7d85acf9c55402ba5cf5",
    )

    /** Gemma 4 E2B packaged for Google's LiteRT-LM runtime (about 2.6 GB), which runs on the GPU or CPU: the fallback. */
    val GEMMA = ModelInfo(
        id = GEMMA_ID,
        name = "On-device AI (Gemma 4 E2B)",
        description = "Answers your questions from your own memories, fully offline once downloaded.",
        ramRequirement = "6 GB RAM recommended",
        sizeBytes = 2_588_147_712L,
        // Pinned to one commit of the model repository, not to "main": a new upload to main would otherwise fail the
        // checksum below for every new install. Checked on 3 November 2026: at this commit the file has the size above and
        // the SHA-256 below (the X-Linked-ETag header of Hugging Face is the file's SHA-256). To move to a newer model,
        // take the commit from https://huggingface.co/api/models/litert-community/gemma-4-E2B-it-litert-lm and update all three.
        downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/cbb97a3e73fd566bd089ca762461458c78ed4761/gemma-4-E2B-it.litertlm",
        expectedSha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
    )

    val CATALOG = listOf(GEMMA_GPU, GEMMA)
}
