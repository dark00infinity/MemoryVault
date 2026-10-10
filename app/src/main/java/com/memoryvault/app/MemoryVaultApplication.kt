package com.memoryvault.app

import android.app.Application
import androidx.work.Configuration
import androidx.work.WorkManager
import com.memoryvault.app.ml.storage.FolderScanWorker
import com.memoryvault.app.ml.storage.ReindexWorker
import dagger.hilt.android.HiltAndroidApp
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import javax.inject.Inject

@HiltAndroidApp
class MemoryVaultApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: androidx.hilt.work.HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        val workManager = WorkManager.getInstance(this)
        FolderScanWorker.enqueuePeriodic(workManager)
        ReindexWorker.enqueue(workManager)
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


