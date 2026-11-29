package com.memoryvault.app.ml.storage

import com.memoryvault.app.core.data.room.DatabaseSafety
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.common.error.UserFacingException
import android.content.Context
import android.provider.DocumentsContract
import androidx.work.Constraints
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.memoryvault.app.core.domain.model.IndexedFolder
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryOrigin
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

    /** Document ids whose copy failed, by folder, to be tried again by later scans. */
    private val retries by lazy { context.getSharedPreferences(RETRY_PREFS, Context.MODE_PRIVATE) }

    // One scan at a time: the periodic, "now" and "more" jobs have different names and could otherwise run together.
    override suspend fun doWork(): Result = scanLock.withLock { scanAll() }

    private suspend fun scanAll(): Result {
        // On the recovery database nothing new is added (see DatabaseSafety.runningOnRecovery); the next scan tries again.
        if (DatabaseSafety.runningOnRecovery) return Result.success()
        var moreWaiting = false
        for (folder in indexedFolderRepository.getFoldersOnce()) {
            val result = runCatching { scanFolder(folder) }
            // A stopped worker stays stopped: runCatching would otherwise swallow the cancellation.
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            val batch = result.getOrNull() ?: continue
            indexedFolderRepository.markScanned(folder.uri, batch.nextCutoff)
            moreWaiting = moreWaiting || batch.moreWaiting
        }
        // A big folder is taken in pieces of ScanPlan.MAX_PER_RUN files; the rest follows straight away.
        if (moreWaiting) enqueueMore(workManager)
        return Result.success()
    }

    /** One query lists the folder; only files changed since the last scan are looked at, and at most a batch is copied in. */
    private suspend fun scanFolder(folder: IndexedFolder): ScanBatch {
        val tree = android.net.Uri.parse(folder.uri)
        val startedAt = System.currentTimeMillis()
        val entries = listFolder(tree)
        val retry = retries.getStringSet(folder.uri, null).orEmpty()
        // Files already in the vault are found in the local database (indexed on the source address); only the ones that
        // changed since the last scan are asked about.
        val known = (ScanPlan.eligible(entries, folder.lastScanDate) + entries.filter { it.documentId in retry })
            .filter { memoryRepository.getMemoryBySourceUri(documentUri(tree, it.documentId).toString()) != null }
            .map { it.documentId }
            .toSet()
        // The cutoff is the time before the listing, so a file that arrives while this runs is seen next time.
        val batch = ScanPlan.plan(entries = entries, lastScan = folder.lastScanDate, now = startedAt, retry = retry, alreadySaved = { it in known })
        // Still listed and not saved; the ones attempted below leave or join this set by how they end.
        val failed = entries.map { it.documentId }.filter { it in retry && it !in known }.toMutableSet()
        // Each file is independently guarded: one failing must not abort the rest of the batch.
        for (entry in batch.files) {
            val outcome = runCatching { copyIn(tree, entry) }
            val error = outcome.exceptionOrNull()
            if (error is CancellationException) throw error
            // A file over the size limit will be over it next time too.
            if (error == null || (error as? UserFacingException)?.kind == UserMessage.FILE_TOO_LARGE) {
                failed.remove(entry.documentId)
            } else {
                failed.add(entry.documentId)
            }
        }
        // Saved before the cutoff moves past these files.
        check(retries.edit().putStringSet(folder.uri, failed).commit()) { "The files to try again could not be saved" }
        return batch
    }

    private fun documentUri(tree: android.net.Uri, documentId: String) = DocumentsContract.buildDocumentUriUsingTree(tree, documentId)

    /** The children of the folder with the five columns that matter, in one provider query. */
    private fun listFolder(tree: android.net.Uri): List<FolderEntry> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val rows = ArrayList<FolderEntry>()
        // No answer is a failed scan, not an empty folder: the cutoff must stay where it is.
        val listing = checkNotNull(context.contentResolver.query(children, projection, null, null, null)) { "The folder could not be listed" }
        listing.use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    FolderEntry(
                        documentId = cursor.getString(0),
                        name = cursor.getString(1),
                        mimeType = cursor.getString(2),
                        sizeBytes = if (cursor.isNull(3)) 0L else cursor.getLong(3),
                        lastModified = if (cursor.isNull(4)) 0L else cursor.getLong(4),
                    ),
                )
            }
        }
        return rows
    }

    private suspend fun copyIn(tree: android.net.Uri, entry: FolderEntry) {
        val uri = documentUri(tree, entry.documentId)
        val sourceUri = uri.toString()
        // Safety net behind ScanPlan: never save the same file twice.
        if (memoryRepository.getMemoryBySourceUri(sourceUri) != null) return
        val filename = entry.name ?: return
        val mimeType = entry.mimeType ?: "application/octet-stream"
        val localPath = fileStorageRepository.copyUriToInternal(uri, filename)
        val memory = MemoryItem(
            filename = filename,
            title = filename.substringBeforeLast("."),
            mimeType = mimeType,
            size = entry.sizeBytes,
            localPath = localPath,
            status = MemoryStatus.PROCESSING,
            type = MemoryType.fromMime(mimeType),
            sourceUri = sourceUri,
            capturedDate = entry.lastModified.takeIf { it > 0 } ?: System.currentTimeMillis(),
            origin = MemoryOrigin.AUTO_IMPORTED,
        )
        val memoryId = try {
            memoryRepository.insertMemory(memory)
        } catch (e: Exception) {
            fileStorageRepository.deleteFile(localPath)
            throw e
        }
        FileProcessingWorker.enqueue(workManager, memoryId)
    }

    companion object {
        internal const val RETRY_PREFS = "folder_scan_retry"
        private val scanLock = Mutex()
        private const val UNIQUE_PERIODIC_NAME = "folder_scan_periodic"
        private const val UNIQUE_ONE_TIME_NAME = "folder_scan_now"

        fun enqueuePeriodic(workManager: WorkManager) {
            // Not while the battery is low: a first scan of a big folder is a lot of reading and recognising.
            val request = PeriodicWorkRequestBuilder<FolderScanWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            workManager.enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        // Unique + KEEP: an app-open/add-folder/scan-now trigger that lands while a
        // scan is already enqueued or running is dropped instead of stacking a
        // concurrent duplicate scan (which could double-ingest the same file).
        /** The rest of a folder that did not fit in one run. Replaces an earlier continuation instead of stacking. */
        internal fun enqueueMore(workManager: WorkManager) {
            val request = OneTimeWorkRequestBuilder<FolderScanWorker>()
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            workManager.enqueueUniqueWork("folder_scan_more", ExistingWorkPolicy.REPLACE, request)
        }

        fun enqueueNow(workManager: WorkManager) {
            val request = OneTimeWorkRequestBuilder<FolderScanWorker>()
                .expeditedIfSupported()
                .build()
            workManager.enqueueUniqueWork(UNIQUE_ONE_TIME_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
