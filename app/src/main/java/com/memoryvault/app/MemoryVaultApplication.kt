package com.memoryvault.app

import android.app.Application
import com.memoryvault.app.core.data.DatabaseGate
import dagger.Lazy
import androidx.work.Configuration
import androidx.work.WorkManager
import com.memoryvault.app.core.common.util.TempFiles
import com.memoryvault.app.ml.model.EmbeddingModelManager
import com.memoryvault.app.ml.model.EmbeddingModelWorker
import com.memoryvault.app.ml.storage.FileProcessingWorker
import com.memoryvault.app.ml.storage.FolderScanWorker
import com.memoryvault.app.ml.storage.ReindexWorker
import com.memoryvault.app.ml.storage.RestartRecovery
import com.memoryvault.app.ml.vector.VectorStore
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import javax.inject.Inject

@HiltAndroidApp
class MemoryVaultApplication : Application(), Configuration.Provider {

    // Everything that reaches the database is Lazy: injecting it here would open the database (key store, upgrades) on
    // the main thread while the app starts. It is built in the background instead (see DatabaseGate).
    @Inject
    lateinit var databaseGate: DatabaseGate

    @Inject
    lateinit var workerFactory: androidx.hilt.work.HiltWorkerFactory

    @Inject
    lateinit var embeddingModel: Lazy<EmbeddingModelManager>

    @Inject
    lateinit var vectorStore: Lazy<VectorStore>

    @Inject
    lateinit var llmService: Lazy<com.memoryvault.app.ml.rag.LlmService>

    @Inject
    lateinit var restartRecovery: Lazy<RestartRecovery>

    @Inject
    lateinit var textEmbedder: com.memoryvault.app.ml.embedding.TextEmbedderEngine

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    /** The answer model is the largest thing in memory: let go of it when the system asks for memory back. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) appScope.launch { runCatching { llmService.get().onMemoryPressure() } }
    }

    override fun onCreate() {
        // Android starts this Application class in every process of the app, including the isolated one in which
        // androidx.pdf reads PDF files (an isolated process has no access to this app's files or to the Keystore). There
        // the app must not start: building it would open the database and the Keystore, crash, and leave the PDF reader
        // waiting for a process that never comes up.
        if (android.os.Process.isIsolated()) return
        super.onCreate()
        installCrashLogger()
        val workManager = WorkManager.getInstance(this)
        FolderScanWorker.enqueuePeriodic(workManager)
        // The search model must be settled before anything is re-indexed, so that stored vectors
        // and questions always come from the same model.
        appScope.launch {
            databaseGate.open()
            // Plaintext copies (camera photos, PDFs being read) that a stopped process left behind.
            runCatching { TempFiles.sweep(this@MemoryVaultApplication) }
            runCatching { embeddingModel.get().restore() }
            runCatching { restartRecovery.get().run(textEmbedder.modelId) { FileProcessingWorker.enqueueIfMissing(workManager, it) } }
            ReindexWorker.enqueue(workManager)
            EmbeddingModelWorker.enqueue(workManager)
            // Read the saved vectors into the search index now, not during the first question.
            runCatching { vectorStore.get().warmUp() }
        }
    }

    /**
     * Writes uncaught exceptions to a local file (never transmitted anywhere — this
     * app makes a "no cloud, no tracking" claim, so a network crash-reporting SDK
     * would contradict it) before letting the platform's default handler proceed,
     * so a crash is at least diagnosable from the device instead of leaving zero trace.
     */
    private fun installCrashLogger() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val stackTrace = StringWriter().also { throwable.printStackTrace(PrintWriter(it)) }.toString()
                File(filesDir, "last_crash.log").writeText(
                    "Thread: ${thread.name}\nTime: ${System.currentTimeMillis()}\n\n$stackTrace",
                )
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}


