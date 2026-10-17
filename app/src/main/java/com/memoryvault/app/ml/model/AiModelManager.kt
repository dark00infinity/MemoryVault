package com.memoryvault.app.ml.model

import android.content.Context
import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.data.repository.ModelCatalog
import com.memoryvault.app.core.domain.model.ModelStatus
import com.memoryvault.app.core.domain.repository.ModelRepository
import com.memoryvault.app.ml.llm.TextGenerator
import com.memoryvault.app.ml.rag.LlmService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AiModelState {
    data object NotDownloaded : AiModelState
    data class Downloading(val progress: Int) : AiModelState
    data object Ready : AiModelState
    data class Failed(val error: UserMessage, val detail: String? = null) : AiModelState
}

/**
 * Owns the single on-device language model (Gemma 4 E2B): download with resume,
 * integrity check, and removal. Lives at app scope so a download keeps going while
 * the user moves between screens.
 */
@Singleton
class AiModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelRepository: ModelRepository,
    private val settingsDataStore: SettingsDataStore,
    private val llmService: LlmService,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val model = ModelCatalog.GEMMA
    private val modelsDir get() = File(context.filesDir, "models").apply { mkdirs() }
    private val finalFile get() = File(modelsDir, "${model.id}.${TextGenerator.LITERT_EXTENSION}")
    private val partFile get() = File(modelsDir, "${model.id}.${TextGenerator.LITERT_EXTENSION}.part")

    private val _state = MutableStateFlow<AiModelState>(AiModelState.NotDownloaded)
    val state: StateFlow<AiModelState> = _state.asStateFlow()

    val sizeBytes: Long get() = model.sizeBytes

    init {
        scope.launch {
            val present = finalFile.exists() && finalFile.length() > 0
            if (present) {
                registerExistingFile()
                removeLegacyModels()
            }
            _state.value = if (present) AiModelState.Ready else AiModelState.NotDownloaded
        }
    }

    /**
     * Earlier versions ran the model on llama.cpp from a GGUF file of about 3 GB. Once the current
     * model is in place that file is dead weight, so it (and any half-downloaded copy) is deleted.
     */
    private fun removeLegacyModels() {
        modelsDir.listFiles()
            ?.filter { it.name.endsWith("." + TextGenerator.LLAMA_EXTENSION) || it.name.endsWith("." + TextGenerator.LLAMA_EXTENSION + ".part") }
            ?.forEach { it.delete() }
    }

    /**
     * The file is the truth: if it is on disk but the database or settings lost track of it (an
     * app-data reset that kept files, a rebuilt database), register it again instead of leaving the
     * app on its no-model fallback while it says the model is ready.
     */
    private suspend fun registerExistingFile() {
        val record = modelRepository.getModelById(model.id)
        val active = settingsDataStore.activeModelId.first()
        if (record?.localPath == finalFile.absolutePath && active == model.id) return
        modelRepository.updateModel(
            model.copy(status = ModelStatus.DOWNLOADED, localPath = finalFile.absolutePath, downloadProgress = 100),
        )
        modelRepository.setActiveModel(model.id)
        settingsDataStore.setActiveModel(model.id)
    }

    fun download() {
        if (downloadJob?.isActive == true || _state.value is AiModelState.Ready) return
        DeviceSupport.errorFor(DeviceSupport.evaluate(context))?.let {
            _state.value = AiModelState.Failed(it)
            return
        }
        val existing = if (partFile.exists()) partFile.length() else 0L
        if (!DownloadPolicy.hasEnoughSpace(modelsDir.usableSpace, existing, model.sizeBytes)) {
            val needed = model.sizeBytes - existing + DownloadPolicy.SPACE_MARGIN_BYTES
            _state.value = AiModelState.Failed(UserMessage.DOWNLOAD_NO_SPACE, DownloadPolicy.gbLabel(needed))
            return
        }
        downloadJob = scope.launch {
            _state.value = AiModelState.Downloading(initialProgress())
            try {
                fetchToPartFile()
                verifyAndInstall()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = when (e) {
                    is UserFacingException -> AiModelState.Failed(e.kind, e.detail)
                    else -> AiModelState.Failed(UserMessage.DOWNLOAD_FAILED)
                }
            }
        }
    }

    fun delete() {
        downloadJob?.cancel()
        scope.launch {
            llmService.unloadModel()
            finalFile.delete()
            partFile.delete()
            modelRepository.updateModel(model.copy(status = ModelStatus.AVAILABLE, localPath = "", downloadProgress = 0))
            settingsDataStore.setActiveModel(null)
            _state.value = AiModelState.NotDownloaded
        }
    }

    private fun initialProgress(): Int {
        val existing = if (partFile.exists()) partFile.length() else 0L
        return ((existing * 100) / model.sizeBytes).toInt().coerceIn(0, 99)
    }

    private fun fetchToPartFile() {
        var existing = if (partFile.exists()) partFile.length() else 0L
        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        val request = Request.Builder()
            .url(model.downloadUrl)
            .apply { if (existing > 0) header("Range", "bytes=$existing-") }
            .build()

        client.newCall(request).execute().use { response ->
            val resumed = when (val action = DownloadPolicy.actionFor(response.code, existing, model.sizeBytes)) {
                DownloadPolicy.Action.AlreadyComplete -> return // fully downloaded earlier; just verify
                DownloadPolicy.Action.DiscardAndRetry -> {
                    partFile.delete()
                    throw UserFacingException(UserMessage.DOWNLOAD_RESTARTED)
                }
                is DownloadPolicy.Action.Fail ->
                    throw UserFacingException(UserMessage.DOWNLOAD_HTTP_ERROR, action.httpCode.toString())
                DownloadPolicy.Action.Resume -> true
                DownloadPolicy.Action.StartOver -> false
            }
            val body = response.body ?: throw UserFacingException(UserMessage.DOWNLOAD_EMPTY)
            if (!resumed) existing = 0L
            val total = existing + body.contentLength()

            FileOutputStream(partFile, resumed).use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var written = existing
                    var lastProgress = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) {
                            val progress = DownloadPolicy.progressPercent(written, total)
                            if (progress != lastProgress) {
                                lastProgress = progress
                                _state.value = AiModelState.Downloading(progress)
                            }
                        }
                    }
                    if (body.contentLength() > 0 && written < total) {
                        throw UserFacingException(UserMessage.DOWNLOAD_INTERRUPTED)
                    }
                }
            }
        }
    }

    private suspend fun verifyAndInstall() {
        val expected = model.expectedSha256
        if (expected != null) {
            val actual = DownloadPolicy.sha256Hex(partFile)
            if (!actual.equals(expected, ignoreCase = true)) {
                partFile.delete()
                throw UserFacingException(UserMessage.DOWNLOAD_CORRUPT)
            }
        }
        finalFile.delete()
        if (!partFile.renameTo(finalFile)) throw UserFacingException(UserMessage.MODEL_SAVE_FAILED)

        modelRepository.updateModel(
            model.copy(status = ModelStatus.DOWNLOADED, localPath = finalFile.absolutePath, downloadProgress = 100),
        )
        modelRepository.setActiveModel(model.id)
        settingsDataStore.setActiveModel(model.id)
        removeLegacyModels()
        _state.value = AiModelState.Ready
    }
}
