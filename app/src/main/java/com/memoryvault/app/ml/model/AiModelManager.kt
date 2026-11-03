package com.memoryvault.app.ml.model

import android.content.Context
import androidx.work.WorkManager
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AiModelState {
    data object NotDownloaded : AiModelState
    data class Downloading(val progress: Int) : AiModelState
    data object Ready : AiModelState
    data class Failed(val error: UserMessage, val detail: String? = null) : AiModelState
}

/**
 * Owns the single on-device language model (Gemma 4 E2B): download with resume, integrity check, and removal.
 *
 * The download runs as foreground work ([AiModelDownloadWorker]) so it survives the person leaving the app. Only one
 * download can write the partial file at a time ([fileLock]), and removing the model first stops a running download
 * and waits for it to let go of the file.
 */
@Singleton
class AiModelManager internal constructor(
    private val context: Context,
    private val modelRepository: ModelRepository,
    private val settingsDataStore: SettingsDataStore,
    private val llmService: LlmService,
    private val workManager: WorkManager,
    private val downloader: ModelDownloader,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        modelRepository: ModelRepository,
        settingsDataStore: SettingsDataStore,
        llmService: LlmService,
        workManager: WorkManager,
    ) : this(context, modelRepository, settingsDataStore, llmService, workManager, ModelDownloader())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Held by whoever writes or removes the model files. */
    private val fileLock = Mutex()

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
            // A download that is running already reports its own progress.
            if (_state.value !is AiModelState.Downloading) {
                _state.value = if (present) AiModelState.Ready else AiModelState.NotDownloaded
            }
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

    fun allowsMobileData(): Boolean = DownloadNetwork.allowsMobileData(context)

    fun setAllowsMobileData(allow: Boolean) = DownloadNetwork.setAllowsMobileData(context, allow)

    /** Checks that the download can start, then hands it to [AiModelDownloadWorker]. */
    fun download() {
        if (_state.value is AiModelState.Downloading || _state.value is AiModelState.Ready) return
        preflightError()?.let {
            _state.value = it
            return
        }
        _state.value = AiModelState.Downloading(initialProgress())
        AiModelDownloadWorker.enqueue(workManager, DownloadNetwork.allowsMobileData(context))
    }

    /** Why a download cannot start on this phone now, or null. */
    private fun preflightError(): AiModelState.Failed? {
        DeviceSupport.errorFor(DeviceSupport.evaluate(context))?.let { return AiModelState.Failed(it) }
        val existing = if (partFile.exists()) partFile.length() else 0L
        if (!DownloadPolicy.hasEnoughSpace(modelsDir.usableSpace, existing, model.sizeBytes)) {
            val needed = model.sizeBytes - existing + DownloadPolicy.SPACE_MARGIN_BYTES
            return AiModelState.Failed(UserMessage.DOWNLOAD_NO_SPACE, DownloadPolicy.gbLabel(needed))
        }
        return null
    }

    /**
     * Downloads, verifies and installs the model; true when it is in place. Called by [AiModelDownloadWorker], and
     * cancelled with it. [onProgress] receives 0 to 99.
     */
    suspend fun runDownload(onProgress: (Int) -> Unit = {}): Boolean = fileLock.withLock {
        if (finalFile.exists() && finalFile.length() > 0) {
            _state.value = AiModelState.Ready
            return@withLock true
        }
        preflightError()?.let {
            _state.value = it
            return@withLock false
        }
        _state.value = AiModelState.Downloading(initialProgress())
        try {
            downloader.fetchWithRetry(model.downloadUrl, partFile, model.sizeBytes, onProgress = { progress ->
                _state.value = AiModelState.Downloading(progress)
                onProgress(progress)
            })
            verifyAndInstall()
            true
        } catch (e: CancellationException) {
            // Stopped on purpose (removed, or the system ended the work); the partial file stays for a later resume.
            if (_state.value is AiModelState.Downloading) _state.value = AiModelState.NotDownloaded
            throw e
        } catch (e: Exception) {
            _state.value = when (e) {
                is UserFacingException -> AiModelState.Failed(e.kind, e.detail)
                else -> AiModelState.Failed(UserMessage.DOWNLOAD_FAILED)
            }
            false
        }
    }

    /** Stops any download, waits until it has let go of the files, then removes the model. */
    fun delete() {
        AiModelDownloadWorker.cancel(workManager)
        scope.launch {
            fileLock.withLock {
                llmService.unloadModel()
                finalFile.delete()
                downloader.discard(partFile)
                modelRepository.updateModel(model.copy(status = ModelStatus.AVAILABLE, localPath = "", downloadProgress = 0))
                settingsDataStore.setActiveModel(null)
                _state.value = AiModelState.NotDownloaded
            }
        }
    }

    private fun initialProgress(): Int {
        val existing = if (partFile.exists()) partFile.length() else 0L
        return ((existing * 100) / model.sizeBytes).toInt().coerceIn(0, 99)
    }

    /** Caller holds [fileLock]. */
    private suspend fun verifyAndInstall() {
        val expected = model.expectedSha256
        check(expected.length == SHA256_LENGTH) { "The catalog entry for ${model.id} has no pinned checksum" }
        val actual = withContext(Dispatchers.IO) { DownloadPolicy.sha256Hex(partFile) }
        if (!actual.equals(expected, ignoreCase = true)) {
            downloader.discard(partFile)
            throw UserFacingException(UserMessage.DOWNLOAD_CORRUPT)
        }
        finalFile.delete()
        if (!partFile.renameTo(finalFile)) throw UserFacingException(UserMessage.MODEL_SAVE_FAILED)
        downloader.discard(partFile)

        modelRepository.updateModel(
            model.copy(status = ModelStatus.DOWNLOADED, localPath = finalFile.absolutePath, downloadProgress = 100),
        )
        modelRepository.setActiveModel(model.id)
        settingsDataStore.setActiveModel(model.id)
        removeLegacyModels()
        _state.value = AiModelState.Ready
    }

    private companion object {
        const val SHA256_LENGTH = 64
    }
}
