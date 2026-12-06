package com.memoryvault.app.ml.model

import android.content.Context
import androidx.work.WorkManager
import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.data.repository.ModelCatalog
import com.memoryvault.app.core.domain.model.ModelInfo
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

    /** A download is under way but has no network it may use; it goes on by itself when there is one. */
    data class WaitingForNetwork(val progress: Int) : AiModelState
    data object Ready : AiModelState

    /** The person chose to do without answers on this phone; search works as always. */
    data object SearchOnly : AiModelState
    data class Failed(val error: UserMessage, val detail: String? = null) : AiModelState
}

/** Which answer model this phone uses. */
enum class AnswerModelChoice { GPU_FILE, GENERAL_FILE, SEARCH_ONLY }

/** What the app can offer about the model files, besides [AiModelState]. */
data class AnswerModelOptions(
    /** The GPU-only file failed here: the person has to choose between the general file and search only. */
    val needsFallbackChoice: Boolean = false,
    /** The general file is already on the phone, so choosing it needs no download. */
    val generalFilePresent: Boolean = false,
    /** An install that has the general file, which may move to the faster GPU file. */
    val canSwitchToGpuFile: Boolean = false,
    /** Bytes of a model file on the phone that is not in use; it is only ever deleted when the person says so. */
    val unusedFileBytes: Long = 0L,
    val choice: AnswerModelChoice = AnswerModelChoice.GPU_FILE,
)

/**
 * Owns the on-device language model (Gemma 4 E2B): which of its two files this phone uses, download with resume, integrity
 * check, and removal. The GPU file is the default. A phone whose GPU cannot run it is offered the general file (larger,
 * slower, runs on the CPU too) or search only, and the choice is remembered. An install that already has the general file
 * keeps it until the person moves to the GPU file. A file is never deleted without being asked.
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

    private val modelsDir get() = File(context.filesDir, "models").apply { mkdirs() }
    private fun fileOf(info: ModelInfo) = File(modelsDir, "${info.id}.${TextGenerator.LITERT_EXTENSION}")
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    @Volatile
    private var choice: AnswerModelChoice = loadChoice()

    private val model get() = if (choice == AnswerModelChoice.GENERAL_FILE) ModelCatalog.GEMMA else ModelCatalog.GEMMA_GPU
    private val finalFile get() = fileOf(model)
    private val partFile get() = File(finalFile.path + ".part")

    /** The stored choice; an install from before the GPU file keeps the general file it has. */
    private fun loadChoice(): AnswerModelChoice {
        prefs.getString(KEY_CHOICE, null)?.let { stored -> return runCatching { AnswerModelChoice.valueOf(stored) }.getOrDefault(AnswerModelChoice.GPU_FILE) }
        val hasGeneral = fileOf(ModelCatalog.GEMMA).let { it.exists() && it.length() > 0 }
        return if (hasGeneral) AnswerModelChoice.GENERAL_FILE else AnswerModelChoice.GPU_FILE
    }

    private fun setChoice(new: AnswerModelChoice) {
        choice = new
        prefs.edit().putString(KEY_CHOICE, new.name).putBoolean(KEY_NEEDS_CHOICE, false).apply()
    }

    /** Set while a stop comes from the person, so that it is not taken for the system pausing the download. */
    @Volatile
    private var stopRequested = false

    fun waitingForNetwork(): Boolean = _state.value is AiModelState.WaitingForNetwork

    /** A download that is meant to go on has this set, so that it can be picked up after the app was stopped. */
    private fun markDownloading(active: Boolean) {
        prefs.edit().putBoolean(KEY_DOWNLOAD_ACTIVE, active).apply()
    }

    private val _options = MutableStateFlow(AnswerModelOptions())
    val options: StateFlow<AnswerModelOptions> = _options.asStateFlow()

    private fun refreshOptions() {
        val general = fileOf(ModelCatalog.GEMMA)
        val gpu = fileOf(ModelCatalog.GEMMA_GPU)
        val unused = listOf(general, gpu).filter { it.exists() && (choice == AnswerModelChoice.SEARCH_ONLY || it != finalFile) }
        _options.value = AnswerModelOptions(
            needsFallbackChoice = prefs.getBoolean(KEY_NEEDS_CHOICE, false),
            generalFilePresent = general.exists() && general.length() > 0,
            // Do not offer the faster file after it failed on this phone.
            canSwitchToGpuFile = choice == AnswerModelChoice.GENERAL_FILE && !prefs.getBoolean(KEY_GPU_FILE_FAILED, false),
            unusedFileBytes = unused.sumOf { it.length() },
            choice = choice,
        )
    }

    private val _state = MutableStateFlow<AiModelState>(AiModelState.NotDownloaded)
    val state: StateFlow<AiModelState> = _state.asStateFlow()

    val sizeBytes: Long get() = model.sizeBytes

    init {
        llmService.onGpuFileFailed = {
            if (choice == AnswerModelChoice.GPU_FILE) {
                prefs.edit().putBoolean(KEY_NEEDS_CHOICE, true).putBoolean(KEY_GPU_FILE_FAILED, true).apply()
                refreshOptions()
            }
        }
        llmService.onGpuFileReady = {
            if (choice == AnswerModelChoice.GPU_FILE) {
                prefs.edit().putBoolean(KEY_NEEDS_CHOICE, false).putBoolean(KEY_GPU_FILE_FAILED, false).apply()
                refreshOptions()
            }
        }
        scope.launch {
            refreshOptions()
            if (choice == AnswerModelChoice.SEARCH_ONLY) {
                _state.value = AiModelState.SearchOnly
                return@launch
            }
            val present = finalFile.exists() && finalFile.length() > 0
            if (present) {
                registerExistingFile()
                removeLegacyModels()
            }
            // A download that is running already reports its own progress.
            if (_state.value !is AiModelState.Downloading) {
                _state.value = if (present) AiModelState.Ready else AiModelState.NotDownloaded
                // The app was stopped in the middle of a download: it goes on from the partial file.
                if (!present && prefs.getBoolean(KEY_DOWNLOAD_ACTIVE, false)) startWork()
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

    /** The answer model file in use changes to the one [new] names: it is used if it is here, otherwise offered for download. */
    private fun moveTo(new: AnswerModelChoice) {
        stopDownload()
        scope.launch {
            fileLock.withLock {
                llmService.unloadModel()
                setChoice(new)
                val nextState = if (new == AnswerModelChoice.SEARCH_ONLY) {
                    settingsDataStore.setActiveModel(null)
                    AiModelState.SearchOnly
                } else if (finalFile.exists() && finalFile.length() > 0) {
                    registerExistingFile()
                    AiModelState.Ready
                } else {
                    settingsDataStore.setActiveModel(null)
                    AiModelState.NotDownloaded
                }
                refreshOptions()
                _state.value = nextState
            }
            if (_state.value == AiModelState.NotDownloaded) download()
        }
    }

    /** After the GPU failed: the larger file, which also runs on the CPU. */
    fun useGeneralFile() = moveTo(AnswerModelChoice.GENERAL_FILE)

    /** After the GPU failed: no answers on this phone; search keeps working. */
    fun useSearchOnly() = moveTo(AnswerModelChoice.SEARCH_ONLY)

    /** The GPU file, for an install that has the general file or that chose search only. The GPU gets a new chance. */
    fun useGpuFile() {
        scope.launch {
            llmService.retryGpu()
            prefs.edit().remove(KEY_GPU_FILE_FAILED).apply()
            moveTo(AnswerModelChoice.GPU_FILE)
        }
    }

    /** Deletes model files that are not in use; only when the person asks. */
    fun deleteUnusedFile() {
        scope.launch {
            fileLock.withLock {
                listOf(ModelCatalog.GEMMA, ModelCatalog.GEMMA_GPU).map(::fileOf)
                    .filter { choice == AnswerModelChoice.SEARCH_ONLY || it != finalFile }
                    .forEach { it.delete() }
                refreshOptions()
            }
        }
    }

    fun allowsMobileData(): Boolean = DownloadNetwork.allowsMobileData(context)

    fun setAllowsMobileData(allow: Boolean) = DownloadNetwork.setAllowsMobileData(context, allow)

    /** Checks that the download can start, then hands it to [AiModelDownloadWorker]. */
    fun download() {
        if (_state.value is AiModelState.Downloading || _state.value is AiModelState.WaitingForNetwork || _state.value is AiModelState.Ready) return
        preflightError()?.let {
            _state.value = it
            return
        }
        startWork()
    }

    private fun startWork(replace: Boolean = false) {
        stopRequested = false
        markDownloading(true)
        val mobile = DownloadNetwork.allowsMobileData(context)
        _state.value = if (DownloadNetwork.available(context, mobile)) AiModelState.Downloading(initialProgress()) else AiModelState.WaitingForNetwork(initialProgress())
        AiModelDownloadWorker.enqueue(workManager, mobile, replace)
    }

    /** The person allows mobile data for a download that is waiting for Wi-Fi. */
    fun useMobileDataNow() {
        DownloadNetwork.setAllowsMobileData(context, true)
        startWork(replace = true)
    }

    private fun stopDownload() {
        stopRequested = true
        markDownloading(false)
        AiModelDownloadWorker.cancel(workManager)
    }

    /** Stops the download; the partial file stays, so that the next start goes on from it. */
    fun cancelDownload() {
        stopDownload()
        _state.value = AiModelState.NotDownloaded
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
            markDownloading(false)
            true
        } catch (e: CancellationException) {
            // Stopped by the person, or paused by the system because the network it may use went away. Either way the
            // partial file stays for a later resume.
            if (_state.value is AiModelState.Downloading) {
                _state.value = if (stopRequested) AiModelState.NotDownloaded else AiModelState.WaitingForNetwork(initialProgress())
            }
            throw e
        } catch (e: java.io.IOException) {
            // The retries ran out with the network still gone.
            _state.value = AiModelState.WaitingForNetwork(initialProgress())
            false
        } catch (e: Exception) {
            val interrupted = e is UserFacingException && e.kind == UserMessage.DOWNLOAD_INTERRUPTED
            _state.value = when {
                interrupted -> AiModelState.WaitingForNetwork(initialProgress())
                e is UserFacingException -> AiModelState.Failed(e.kind, e.detail)
                else -> AiModelState.Failed(UserMessage.DOWNLOAD_FAILED)
            }
            if (!interrupted) markDownloading(false)
            false
        }
    }

    /** Stops any download, waits until it has let go of the files, then removes the model. */
    fun delete() {
        stopDownload()
        scope.launch {
            fileLock.withLock {
                llmService.unloadModel()
                finalFile.delete()
                downloader.discard(partFile)
                modelRepository.updateModel(model.copy(status = ModelStatus.AVAILABLE, localPath = "", downloadProgress = 0))
                settingsDataStore.setActiveModel(null)
                _state.value = AiModelState.NotDownloaded
                refreshOptions()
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
        refreshOptions()
        // Find out now whether this phone's GPU can run it, not at the first question.
        scope.launch {
            if (llmService.ensureModelLoaded() && !llmService.keepsModelWarm()) llmService.unloadModel()
        }
    }

    private companion object {
        const val SHA256_LENGTH = 64
        const val PREFS = "answer_model"
        const val KEY_CHOICE = "choice"
        const val KEY_NEEDS_CHOICE = "needs_fallback_choice"
        const val KEY_DOWNLOAD_ACTIVE = "download_active"
        const val KEY_GPU_FILE_FAILED = "gpu_file_failed"
    }
}
