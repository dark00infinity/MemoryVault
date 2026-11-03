package com.memoryvault.app.ml.storage

import com.memoryvault.app.core.data.room.DatabaseSafety
import kotlinx.coroutines.CancellationException
import android.content.Context
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.IndexedFolderRepository
import com.memoryvault.app.core.domain.repository.MemoryRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Scans user-opted-in SAF folders (Screenshots, Downloads, etc.) for files not
 * already in the vault, and feeds new ones into the existing upload pipeline
 * (encrypt-copy -> FileProcessingWorker) so they become searchable without the
 * user ever tapping Upload. One level deep, non-recursive.
 */
@HiltWorker
class FolderScanWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted workerParams: WorkerParameters,
    private val indexedFolderRepository: IndexedFolderRepository,
    private val memoryRepository: MemoryRepository,
    private val fileStorageRepository: FileStorageRepository,
    private val workManager: WorkManager,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        // On the recovery database nothing new is added (see DatabaseSafety.runningOnRecovery); the next scan tries again.
        if (DatabaseSafety.runningOnRecovery) return Result.success()
        val folders = indexedFolderRepository.getFoldersOnce()
        for (folder in folders) {
            val result = runCatching { scanFolder(folder.uri) }
            // A stopped worker stays stopped: runCatching would otherwise swallow the cancellation.
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            if (result.isSuccess) {
                indexedFolderRepository.markScanned(folder.uri, System.currentTimeMillis())
            }
        }
        return Result.success()
    }

    private suspend fun scanFolder(treeUri: String) {
        val root = DocumentFile.fromTreeUri(context, android.net.Uri.parse(treeUri)) ?: return
        if (!root.isDirectory) return

        // Each file is independently guarded: one file failing (e.g. an unexpected
        // DocumentFile error) must not abort the rest of the folder and block
        // markScanned for files that already ingested fine this run.
        for (file in root.listFiles()) {
            runCatching { processOneFile(file) }.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        }
    }

    private suspend fun processOneFile(file: DocumentFile) {
        if (file.isDirectory || !file.isFile) return
        val sourceUri = file.uri.toString()
        if (memoryRepository.getMemoryBySourceUri(sourceUri) != null) return

        val filename = file.name ?: return
        val mimeType = file.type ?: "application/octet-stream"
        // Videos, installers and archives cannot be searched; don't copy them into the vault.
        if (!ScanPolicy.shouldIngest(mimeType, file.length())) return
        val type = MemoryType.fromMime(mimeType)

        val localPath = runCatching {
            fileStorageRepository.copyUriToInternal(file.uri, filename)
        }.getOrNull() ?: return

        val memory = MemoryItem(
            filename = filename,
            title = filename.substringBeforeLast("."),
            mimeType = mimeType,
            size = file.length(),
            localPath = localPath,
            status = MemoryStatus.PROCESSING,
            type = type,
            sourceUri = sourceUri,
            capturedDate = file.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis(),
            origin = com.memoryvault.app.core.domain.model.MemoryOrigin.AUTO_IMPORTED,
        )
        val memoryId = memoryRepository.insertMemory(memory)
        FileProcessingWorker.enqueue(workManager, memoryId)
    }

    companion object {
        private const val UNIQUE_PERIODIC_NAME = "folder_scan_periodic"
        private const val UNIQUE_ONE_TIME_NAME = "folder_scan_now"

        fun enqueuePeriodic(workManager: WorkManager) {
            val request = PeriodicWorkRequestBuilder<FolderScanWorker>(15, TimeUnit.MINUTES).build()
            workManager.enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        // Unique + KEEP: an app-open/add-folder/scan-now trigger that lands while a
        // scan is already enqueued or running is dropped instead of stacking a
        // concurrent duplicate scan (which could double-ingest the same file).
        fun enqueueNow(workManager: WorkManager) {
            val request = OneTimeWorkRequestBuilder<FolderScanWorker>()
                .expeditedIfSupported()
                .build()
            workManager.enqueueUniqueWork(UNIQUE_ONE_TIME_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
