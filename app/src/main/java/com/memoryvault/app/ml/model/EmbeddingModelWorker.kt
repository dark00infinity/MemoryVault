package com.memoryvault.app.ml.model

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.memoryvault.app.ml.storage.ReindexWorker
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Downloads the better search model (about 184 MB) once, on an unmetered network, resuming where
 * it left off after an interruption. When it is in place the saved items are re-embedded.
 */
@HiltWorker
class EmbeddingModelWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val manager: EmbeddingModelManager,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        // The file on the server no longer matches the pinned checksum: stop downloading it in the background.
        if (!manager.autoDownloadAllowed()) return Result.success()
        if (!manager.download()) return if (manager.autoDownloadAllowed()) Result.retry() else Result.success()
        // Replace, not keep: a re-index that is already running may have just missed the cleared vectors.
        ReindexWorker.enqueue(WorkManager.getInstance(applicationContext), replace = true)
        return Result.success()
    }

    companion object {
        private const val NAME = "embedding_model_download"

        fun enqueue(workManager: WorkManager) {
            val request = OneTimeWorkRequestBuilder<EmbeddingModelWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .setRequiresStorageNotLow(true)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            workManager.enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
