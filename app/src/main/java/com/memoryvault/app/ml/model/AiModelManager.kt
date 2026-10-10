package com.memoryvault.app.ml.model

import android.content.Context
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.data.repository.ModelCatalog
import com.memoryvault.app.core.domain.model.ModelStatus
import com.memoryvault.app.core.domain.repository.ModelRepository
import com.memoryvault.app.ml.rag.LlmService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AiModelState {
    data object NotDownloaded : AiModelState
    data class Downloading(val progress: Int) : AiModelState
    data object Ready : AiModelState
    data class Failed(val message: String) : AiModelState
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
    private val finalFile get() = File(modelsDir, "${model.id}.gguf")
    private val partFile get() = File(modelsDir, "${model.id}.gguf.part")

    private val _state = MutableStateFlow<AiModelState>(AiModelState.NotDownloaded)
    val state: StateFlow<AiModelState> = _state.asStateFlow()

    val sizeBytes: Long get() = model.sizeBytes

    init {
        scope.launch {
            _state.value = if (finalFile.exists() && finalFile.length() > 0) {
                AiModelState.Ready
            } else {
                AiModelState.NotDownloaded
            }
        }
    }

    fun download() {
        if (downloadJob?.isActive == true || _state.value is AiModelState.Ready) return
        downloadJob = scope.launch {
            _state.value = AiModelState.Downloading(initialProgress())
            try {
                fetchToPartFile()
                verifyAndInstall()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = AiModelState.Failed(e.message ?: "Download failed. Check your connection and try again.")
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
            if (response.code == 416) {
                // Stale/complete partial file — start over rather than loop.
                partFile.delete()
                throw IllegalStateException("Download restarted, please try again")
            }
            if (!response.isSuccessful) throw IllegalStateException("Download failed (HTTP ${response.code})")
            val body = response.body ?: throw IllegalStateException("Empty response")

            val resumed = response.code == 206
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
                            val progress = ((written * 100) / total).toInt().coerceIn(0, 99)
                            if (progress != lastProgress) {
                                lastProgress = progress
                                _state.value = AiModelState.Downloading(progress)
                            }
                        }
                    }
                    if (body.contentLength() > 0 && written < total) {
                        throw IllegalStateException("Download interrupted, tap Download to resume")
                    }
                }
            }
        }
    }

    private suspend fun verifyAndInstall() {
        val expected = model.expectedSha256
        if (expected != null) {
            val digest = MessageDigest.getInstance("SHA-256")
            partFile.inputStream().use { input ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(expected, ignoreCase = true)) {
                partFile.delete()
                throw IllegalStateException("The downloaded file failed its integrity check. Please try again.")
            }
        }
        finalFile.delete()
        if (!partFile.renameTo(finalFile)) throw IllegalStateException("Couldn't save the model file")

        modelRepository.updateModel(
            model.copy(status = ModelStatus.DOWNLOADED, localPath = finalFile.absolutePath, downloadProgress = 100),
        )
        modelRepository.setActiveModel(model.id)
        settingsDataStore.setActiveModel(model.id)
        _state.value = AiModelState.Ready
    }
}
