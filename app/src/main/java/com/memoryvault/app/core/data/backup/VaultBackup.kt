package com.memoryvault.app.core.data.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import com.memoryvault.app.core.common.util.TempFiles
import kotlinx.coroutines.CancellationException
import android.provider.DocumentsContract
import androidx.work.WorkManager
import com.memoryvault.app.core.common.util.FileLimits
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryOrigin
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.MemoryRepository
import com.memoryvault.app.ml.storage.FileProcessingWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Export vault" and "Import vault" (Settings): the saved items, with their notes, tags, dates and original files, go to
 * one passphrase-protected file the person keeps (see [BackupCodec]) and can be read back on another phone. The search
 * vectors are not exported; imported items are read again by the phone's own models, as any added file is.
 */
@Singleton
class VaultBackup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val memoryRepository: MemoryRepository,
    private val fileStorage: FileStorageRepository,
    private val workManager: WorkManager,
) {
    /** [items] were written; [skipped] had no readable file and are left out. */
    data class Exported(val items: Int, val skipped: Int)

    /** [added] are new on this phone and are being read; [alreadyThere] have the same id as an item here and were left as they are. */
    data class Imported(val added: Int, val alreadyThere: Int)

    suspend fun export(destination: Uri, passphrase: CharArray, iterations: Int = BackupCodec.DEFAULT_ITERATIONS): Exported =
        withContext(Dispatchers.IO) {
            val all = memoryRepository.getAllMemories().first()
            val withFile = all.filter { it.localPath.isNotBlank() && File(it.localPath).isFile }
            val meta = withFile.map { it.toBackupItem() }
            val byId = withFile.associateBy { it.id }
            var unreadable = 0
            try {
                val out = context.contentResolver.openOutputStream(destination, "w") ?: throw java.io.IOException("Cannot write to $destination")
                out.buffered().use { stream ->
                    BackupCodec.write(stream, passphrase, meta.asSequence(), iterations) { item ->
                        val path = byId.getValue(item.id).localPath
                        // One file that cannot be read is left out and counted; it must not cost the backup of all the others.
                        try {
                            runBlocking { fileStorage.readFile(path) }.takeIf { File(path).isFile }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "A stored file could not be read and is left out of the export", e)
                            null
                        }.also { if (it == null) unreadable++ }
                    }
                }
            } catch (e: Exception) {
                // A half-written backup that looks like a backup is worse than none.
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, destination) }
                throw e
            }
            Exported(items = meta.size - unreadable, skipped = all.size - meta.size + unreadable)
        }

    suspend fun import(source: Uri, passphrase: CharArray): Imported = withContext(Dispatchers.IO) {
        check(!DatabaseSafety.runningOnRecovery) { "The vault is read-only while it is being recovered" }
        var added = 0
        var already = 0
        val input = context.contentResolver.openInputStream(source) ?: throw java.io.IOException("Cannot read $source")
        input.buffered().use { stream ->
            BackupCodec.read(stream, passphrase) { item ->
                // The same id is the same item (an import run twice, or a backup of this very phone); an item that only
                // looks the same has its own id and is kept as a second copy.
                if (runBlocking { memoryRepository.getMemoryById(item.id) } != null) {
                    already++
                    return@read
                }
                val temp = File.createTempFile(TempFiles.IMPORT_PREFIX, null, context.cacheDir)
                try {
                    temp.writeBytes(item.content)
                    val stored = runBlocking { fileStorage.copyUriToInternal(Uri.fromFile(temp), item.filename) }
                    try {
                        runBlocking { memoryRepository.insertMemory(item.toMemory(stored)) }
                    } catch (e: Exception) {
                        runCatching { runBlocking { fileStorage.deleteFile(stored) } }
                        throw e
                    }
                    FileProcessingWorker.enqueue(workManager, item.id)
                    added++
                } finally {
                    runCatching { temp.delete() }
                }
            }
        }
        Imported(added, already)
    }

    private companion object {
        const val TAG = "VaultBackup"
    }

    private fun MemoryItem.toBackupItem() = BackupItem(
        id = id, filename = filename, title = title, mimeType = mimeType, tags = tags, userNote = userNote, ocrText = ocrText,
        extractedText = extractedText, capturedDate = capturedDate, uploadDate = uploadDate, origin = origin.name, type = type.name,
    )

    private fun BackupItem.toMemory(storedPath: String) = MemoryItem(
        id = id, filename = filename, title = title.ifBlank { filename }, uploadDate = uploadDate, modifiedDate = System.currentTimeMillis(),
        mimeType = mimeType, size = content.size.toLong().coerceAtMost(FileLimits.MAX_FILE_BYTES), tags = tags, userNote = userNote,
        ocrText = ocrText, extractedText = extractedText, localPath = storedPath,
        // Read again on this phone: the file is checked and the search text made by this phone's models.
        status = MemoryStatus.PROCESSING, type = enumOr(type, MemoryType.fromMime(mimeType)),
        capturedDate = capturedDate.takeIf { it > 0 } ?: uploadDate, origin = enumOr(origin, MemoryOrigin.CAPTURED),
    )

    private inline fun <reified E : Enum<E>> enumOr(name: String, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback
}
