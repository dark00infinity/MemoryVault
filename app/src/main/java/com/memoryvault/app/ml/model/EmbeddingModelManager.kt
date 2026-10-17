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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface EmbeddingModelState {
    data object NotDownloaded : EmbeddingModelState
    data class Downloading(val progress: Int) : EmbeddingModelState
    data object Ready : EmbeddingModelState
    data class Failed(val error: UserMessage, val detail: String? = null) : EmbeddingModelState
}

/** The better search model: where it comes from and how to check it. */
object EmbeddingModelCatalog {
    const val ID = "embeddinggemma-300m-int4int8"
    const val FILE_NAME = "embedding_gemma.task"
    const val SIZE_BYTES = 183_816_181L
    const val DOWNLOAD_URL =
        "https://storage.googleapis.com/mediapipe-models/text_embedder/embedding_gemma/int4int8/latest/embedding_gemma.task"
    const val SHA256 = "913b7a1edc7c7c3d1da3979ec1d0648ed9e0a370f181bb59ab177ca4b97707ad"
}

/**
 * Owns the downloaded search model (EmbeddingGemma, about 184 MB): a one-time, resumable download,
 * an integrity check, and the switch from the bundled model. Until it is in place search keeps
 * working with the bundled model; after the switch every saved item is re-embedded in the
 * background from its stored text (see FileProcessingService.reindexIfNeeded).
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
    private val lock = Mutex()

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

    private val _state = MutableStateFlow<EmbeddingModelState>(EmbeddingModelState.NotDownloaded)
    val state: StateFlow<EmbeddingModelState> = _state.asStateFlow()

    /**
     * Brings the engine in line with what is on disk. Called once at app start, before any
     * search or re-indexing, so vectors and questions always come from the same model.
     */
    suspend fun restore() = withContext(Dispatchers.IO) {
        lock.withLock {
            val active = settings.embeddingModel.first() == EmbeddingModelCatalog.ID
            val present = isComplete(finalFile)
            when {
                active && present -> {
                    engine.useModel(finalFile)
                    _state.value = EmbeddingModelState.Ready
                }
                active && !present -> {
                    // The file is gone (storage cleared): go back to the bundled model.
                    switchTo(null)
                    _state.value = EmbeddingModelState.NotDownloaded
                }
                !active && present -> {
                    // Downloaded but never switched (interrupted): finish the switch.
                    switchTo(finalFile)
                    _state.value = EmbeddingModelState.Ready
                }
                else -> _state.value = EmbeddingModelState.NotDownloaded
            }
        }
    }

    /**
     * Downloads (resuming a partial file), verifies and switches to the model. Returns true when
     * the model is in place. Safe to call again after a failure.
     */
    suspend fun download(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (_state.value is EmbeddingModelState.Ready && isComplete(finalFile)) return@withLock true
            try {
                val existing = if (partFile.exists()) partFile.length() else 0L
                if (!DownloadPolicy.hasEnoughSpace(modelsDir.usableSpace, existing, EmbeddingModelCatalog.SIZE_BYTES)) {
                    _state.value = EmbeddingModelState.Failed(UserMessage.DOWNLOAD_NO_SPACE)
                    return@withLock false
                }
                _state.value = EmbeddingModelState.Downloading(initialProgress())
                fetchToPartFile()
                val actual = DownloadPolicy.sha256Hex(partFile)
                if (!actual.equals(EmbeddingModelCatalog.SHA256, ignoreCase = true)) {
                    partFile.delete()
                    throw UserFacingException(UserMessage.DOWNLOAD_CORRUPT)
                }
                finalFile.delete()
                if (!partFile.renameTo(finalFile)) throw UserFacingException(UserMessage.MODEL_SAVE_FAILED)
                switchTo(finalFile)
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

    /** Uses [file] (or the bundled model when null): drops the old vectors, which are of no use to the new model. */
    private suspend fun switchTo(file: File?) {
        // The old vectors stay in the database (tagged with their model) until each chunk has a new one,
        // so an interrupted or failed switch loses nothing; only the in-memory index is dropped.
        vectorStore.deleteAll()
        engine.useModel(file)
        settings.setEmbeddingModel(if (file == null) null else EmbeddingModelCatalog.ID)
    }

    private fun isComplete(file: File) = file.exists() && file.length() == expectedSize

    private fun initialProgress(): Int {
        val existing = if (partFile.exists()) partFile.length() else 0L
        return ((existing * 100) / EmbeddingModelCatalog.SIZE_BYTES).toInt().coerceIn(0, 99)
    }

    private fun fetchToPartFile() {
        var existing = if (partFile.exists()) partFile.length() else 0L
        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(EmbeddingModelCatalog.DOWNLOAD_URL)
            .apply { if (existing > 0) header("Range", "bytes=$existing-") }
            .build()

        client.newCall(request).execute().use { response ->
            val resumed = when (val action = DownloadPolicy.actionFor(response.code, existing, EmbeddingModelCatalog.SIZE_BYTES)) {
                DownloadPolicy.Action.AlreadyComplete -> return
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
                                _state.value = EmbeddingModelState.Downloading(progress)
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
}
