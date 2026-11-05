package com.memoryvault.app.ml.storage

import kotlinx.coroutines.CancellationException
import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * WorkManager worker that processes an uploaded file in the background:
 * OCR → text extraction → chunking → embedding generation → vector indexing.
 * This ensures the UI is never blocked during file processing.
 */
@HiltWorker
class FileProcessingWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val fileProcessingService: FileProcessingService,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val memoryId = inputData.getString(KEY_MEMORY_ID) ?: return Result.failure()
        return try {
            fileProcessingService.processFile(memoryId)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val KEY_MEMORY_ID = "memory_id"

        // Unique per memoryId + REPLACE: a re-enqueue for the same memory (e.g. after
        // AddNoteViewModel.save()) cancels any still-running processFile() for that id
        // instead of racing it — the in-flight run's stale in-memory MemoryItem snapshot
        // would otherwise overwrite whatever the newer run just wrote.
        /** Stops processing of an item that is being deleted, so it does not write results for something that no longer exists. */
        fun cancel(workManager: WorkManager, memoryId: String) {
            workManager.cancelUniqueWork("file_processing_$memoryId")
        }

        fun enqueue(workManager: WorkManager, memoryId: String) {
            workManager.enqueueUniqueWork("file_processing_$memoryId", ExistingWorkPolicy.REPLACE, request(memoryId))
        }

        /** For an item left unfinished by a restart: work that WorkManager still holds for it is left alone. */
        fun enqueueIfMissing(workManager: WorkManager, memoryId: String) {
            workManager.enqueueUniqueWork("file_processing_$memoryId", ExistingWorkPolicy.KEEP, request(memoryId))
        }

        private fun request(memoryId: String) =
            OneTimeWorkRequestBuilder<FileProcessingWorker>()
                .setInputData(workDataOf(KEY_MEMORY_ID to memoryId))
                // Asks the OS to run this promptly rather than deferring it under Doze/App
                // Standby; falls back to regular (non-expedited) scheduling once the
                // expedited quota is exhausted instead of failing to enqueue.
                .expeditedIfSupported()
                .build()
    }
}
