package com.memoryvault.app.ml.model

import android.content.Context
import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import com.memoryvault.app.ml.vector.VectorStore
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.work.WorkManager
import com.memoryvault.app.ml.storage.ReindexWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface EmbeddingModelState {
    data object NotDownloaded : EmbeddingModelState
    data class Downloading(val progress: Int) : EmbeddingModelState
    data object Ready : EmbeddingModelState
    data class Failed(val error: UserMessage, val detail: String? = null) : EmbeddingModelState
}

/**
 * The search model: where it comes from and how to check it. The current one is EmbeddingGemma 2 (text, 270M, a LiteRT-LM
 * file); the first EmbeddingGemma (a MediaPipe .task file) is kept as the legacy model for people who have it, until all
 * their saved items have been re-embedded by the new one.
 */
object EmbeddingModelCatalog {
    const val ID = "embeddinggemma-2-270m-litertlm"
    const val FILE_NAME = "embeddinggemma-2-text-270m.litertlm"
    const val SIZE_BYTES = 164_626_432L
    // A commit of the model repository, not "main": a new upload to the repository cannot change what this address serves
    // (and fail the pinned checksum for every new install). Checked on 4 November 2026: this commit serves the file below,
    // 164,626,432 bytes, with ranged requests; the SHA-256 is the one the server lists for it (X-Linked-ETag) and the one
    // of the file the quality runs used. To move to a newer model, check the new commit's file the same way.
    const val DOWNLOAD_URL =
        "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/9be6e8b90982095dc05c2bd162e4b954ee4dbac7/embeddinggemma-2-text-270m.litertlm"
    const val SHA256 = "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb"

    const val LEGACY_ID = "embeddinggemma-300m-int4int8"
    const val LEGACY_FILE_NAME = "embedding_gemma.task"
    const val LEGACY_SIZE_BYTES = 183_816_181L
}

/**
 * Owns the downloaded search model (EmbeddingGemma 2, about 165 MB): a one-time, resumable download,
 * an integrity check, and the switch from the bundled model or from the first EmbeddingGemma. Until it is in place search
 * keeps working with the model the person has; after the switch every saved item is re-embedded in the background from
 * its stored text (see FileProcessingService.reindexIfNeeded). The first EmbeddingGemma's file is kept until every chunk
 * has a vector from the new model ([finishMigration]); if the new model cannot make a vector when the app starts, the
 * app goes back to the old file, which is why it is not deleted earlier.
 */
@Singleton
class EmbeddingModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
    private val engine: TextEmbedderEngine,
    private val chunkDao: ChunkDao,
    private val vectorStore: VectorStore,
) {
    private val modelsDir get() = File(context.filesDir, "models").apply { mkdirs() }
    private val finalFile get() = File(modelsDir, EmbeddingModelCatalog.FILE_NAME)
    private val partFile get() = File(modelsDir, EmbeddingModelCatalog.FILE_NAME + ".part")
    private val legacyFile get() = File(modelsDir, EmbeddingModelCatalog.LEGACY_FILE_NAME)
    private val lock = Mutex()
    private val downloader = ModelDownloader()
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    private fun checksumFailures(): Int = prefs.getInt(KEY_CHECKSUM_FAILURES, 0)

    /**
     * Whether the background download should still try. After [MAX_CHECKSUM_FAILURES] downloads that did not match the
     * pinned checksum (the file on the server was replaced) it stops, search stays on the bundled model, and the
     * person can still start a download by hand.
     */
    fun autoDownloadAllowed(): Boolean = checksumFailures() < MAX_CHECKSUM_FAILURES

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Rebuilding progress as (chunks with a vector, all chunks); the two are equal when there is
     * nothing to rebuild. Changes as the background re-indexing works through the saved items.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val reindexProgress: Flow<Pair<Int, Int>>
        get() = _state.flatMapLatest {
        combine(chunkDao.observeCount(), chunkDao.observeNeedingEmbedding(engine.modelId)) { total, missing -> (total - missing) to total }
    }

    /** Starts the download now, on any network, for a user who does not want to wait for Wi-Fi. */
    fun downloadNow() {
        if (_state.value is EmbeddingModelState.Downloading) return
        scope.launch {
            if (download()) ReindexWorker.enqueue(WorkManager.getInstance(context), replace = true)
        }
    }

    /** The size a complete download has; tests use a small stand-in file. */
    internal var expectedSize = EmbeddingModelCatalog.SIZE_BYTES
    internal var legacyExpectedSize = EmbeddingModelCatalog.LEGACY_SIZE_BYTES

    private val _state = MutableStateFlow<EmbeddingModelState>(EmbeddingModelState.NotDownloaded)
    val state: StateFlow<EmbeddingModelState> = _state.asStateFlow()

    /**
     * Brings the engine in line with what is on disk. Called once at app start, before any
     * search or re-indexing, so vectors and questions always come from the same model.
     */
    suspend fun restore() = withContext(Dispatchers.IO) {
        lock.withLock {
            val active = settings.embeddingModel.first()
            val current = isComplete(finalFile)
            val legacy = isLegacyComplete(legacyFile)
            when {
                current -> {
                    if (active != EmbeddingModelCatalog.ID) switchTo(finalFile, EmbeddingModelCatalog.ID) else engine.useModel(finalFile)
                    if (engine.embed(PROBE_TEXT) == null) {
                        // The new model cannot make a vector on this phone: go back to the old file if it is still there.
                        prefs.edit().putInt(KEY_CHECKSUM_FAILURES, checksumFailures() + 1).apply()
                        finalFile.delete()
                        if (legacy) {
                            switchTo(legacyFile, EmbeddingModelCatalog.LEGACY_ID)
                            _state.value = EmbeddingModelState.Ready
                        } else {
                            switchTo(null, null)
                            _state.value = EmbeddingModelState.NotDownloaded
                        }
                    } else {
                        _state.value = EmbeddingModelState.Ready
                    }
                }
                legacy -> {
                    // The first EmbeddingGemma stays in use until the new model has been downloaded.
                    if (active != EmbeddingModelCatalog.LEGACY_ID) switchTo(legacyFile, EmbeddingModelCatalog.LEGACY_ID) else engine.useModel(legacyFile)
                    _state.value = EmbeddingModelState.Ready
                }
                active != null -> {
                    // The file is gone (storage cleared): go back to the bundled model.
                    switchTo(null, null)
                    _state.value = EmbeddingModelState.NotDownloaded
                }
                else -> _state.value = EmbeddingModelState.NotDownloaded
            }
        }
    }

    /**
     * Deletes the first EmbeddingGemma's file once the new model is in use and every chunk has a vector from it. Until
     * then the file is the way back. Called when a re-index has finished.
     */
    suspend fun finishMigration() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!legacyFile.exists()) return@withLock
            if (settings.embeddingModel.first() != EmbeddingModelCatalog.ID) return@withLock
            if (chunkDao.countNeedingEmbedding(engine.modelId) > 0) return@withLock
            legacyFile.delete()
        }
    }

    /**
     * Downloads (resuming a partial file), verifies and switches to the model. Returns true when
     * the model is in place. Safe to call again after a failure.
     */
    suspend fun download(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (isComplete(finalFile)) return@withLock true
            try {
                val existing = if (partFile.exists()) partFile.length() else 0L
                if (!DownloadPolicy.hasEnoughSpace(modelsDir.usableSpace, existing, EmbeddingModelCatalog.SIZE_BYTES)) {
                    _state.value = EmbeddingModelState.Failed(UserMessage.DOWNLOAD_NO_SPACE)
                    return@withLock false
                }
                _state.value = EmbeddingModelState.Downloading(initialProgress())
                downloader.fetchWithRetry(EmbeddingModelCatalog.DOWNLOAD_URL, partFile, EmbeddingModelCatalog.SIZE_BYTES, onProgress = { progress ->
                    _state.value = EmbeddingModelState.Downloading(progress)
                })
                val actual = DownloadPolicy.sha256Hex(partFile)
                if (!actual.equals(EmbeddingModelCatalog.SHA256, ignoreCase = true)) {
                    downloader.discard(partFile)
                    // Counted, so the automatic download stops fetching 165 MB again and again.
                    prefs.edit().putInt(KEY_CHECKSUM_FAILURES, checksumFailures() + 1).apply()
                    throw UserFacingException(UserMessage.DOWNLOAD_CORRUPT)
                }
                prefs.edit().remove(KEY_CHECKSUM_FAILURES).apply()
                finalFile.delete()
                if (!partFile.renameTo(finalFile)) throw UserFacingException(UserMessage.MODEL_SAVE_FAILED)
                downloader.discard(partFile)
                switchTo(finalFile, EmbeddingModelCatalog.ID)
                _state.value = EmbeddingModelState.Ready
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = when (e) {
                    is UserFacingException -> EmbeddingModelState.Failed(e.kind, e.detail)
                    else -> EmbeddingModelState.Failed(UserMessage.DOWNLOAD_FAILED)
                }
                false
            }
        }
    }

    /** Uses [file] (or the bundled model when null) and remembers it as [id]: the old vectors wait to be rebuilt. */
    private suspend fun switchTo(file: File?, id: String?) {
        // The old vectors stay in the database (tagged with their model) until each chunk has a new one,
        // so an interrupted or failed switch loses nothing; only the in-memory index is dropped.
        vectorStore.deleteAll()
        engine.useModel(file)
        settings.setEmbeddingModel(id)
    }

    private fun isComplete(file: File) = file.exists() && file.length() == expectedSize

    private fun isLegacyComplete(file: File) = file.exists() && file.length() == legacyExpectedSize

    private fun initialProgress(): Int {
        val existing = if (partFile.exists()) partFile.length() else 0L
        return ((existing * 100) / EmbeddingModelCatalog.SIZE_BYTES).toInt().coerceIn(0, 99)
    }

    private companion object {
        const val PREFS = "embedding_model"
        const val KEY_CHECKSUM_FAILURES = "checksum_failures"
        const val MAX_CHECKSUM_FAILURES = 3
        const val PROBE_TEXT = "The electricity bill is due on 20 September."
    }
}
