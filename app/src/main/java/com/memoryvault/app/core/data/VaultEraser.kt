package com.memoryvault.app.core.data

import android.content.Context
import android.util.Log
import com.memoryvault.app.core.common.util.TempFiles
import com.memoryvault.app.core.data.repository.FileStorageRepositoryImpl
import com.memoryvault.app.core.data.repository.OcrBoxStore
import com.memoryvault.app.core.data.repository.ThumbnailStore
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.core.data.room.SqlCipherKeyedFile
import com.memoryvault.app.core.domain.repository.MemoryRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Delete all my data": the saved items, the answer reports (they hold questions and answers), and every other place a
 * copy of either can be: database copies made before upgrades or set aside as damaged, files no item points to any
 * more, temporary plaintext files and the crash log. Settings, keys and downloaded models are kept.
 *
 * While the app runs on its recovery database (see [DatabaseSafety.runningOnRecovery]) only what is shown is deleted:
 * the copies and files on disk are then the only way to get the person's items back.
 */
@Singleton
class VaultEraser @Inject constructor(
    @ApplicationContext private val context: Context,
    private val memoryRepository: MemoryRepository,
    private val answerReports: AnswerReports,
) {
    suspend fun eraseAll() = withContext(Dispatchers.IO) {
        val recovering = DatabaseSafety.runningOnRecovery
        // Listed before the items go, so that a file being added at this moment is not taken with them.
        val storedFiles = File(context.filesDir, FileStorageRepositoryImpl.STORAGE_DIR).listFiles().orEmpty()
        memoryRepository.deleteAllMemories()
        answerReports.clear()
        if (recovering) return@withContext
        val leftovers = storedFiles.toList() + databaseCopies() + File(context.filesDir, CRASH_LOG) + File(context.filesDir, ThumbnailStore.FOLDER) + File(context.filesDir, OcrBoxStore.FOLDER)
        val kept = leftovers.count { it.exists() && !it.deleteRecursively() }
        if (kept > 0) Log.w(TAG, "$kept file(s) could not be deleted")
        TempFiles.sweep(context, now = Long.MAX_VALUE)
        DatabaseSafety.clearFailure(context)
    }

    /** Everything beside the live database that holds, or held, saved items. */
    private fun databaseCopies(): List<File> {
        val folder = context.getDatabasePath(MemoryVaultDatabase.DATABASE_NAME).parentFile ?: return emptyList()
        return folder.listFiles().orEmpty().filter { file ->
            val name = file.name
            name == DatabaseSafety.DIRECTORY ||
                name == SqlCipherKeyedFile.BACKUP_DIRECTORY ||
                name.startsWith(MemoryVaultDatabase.RECOVERY_DATABASE_NAME) ||
                name.startsWith(MemoryVaultDatabase.DATABASE_NAME) && COPY_MARKS.any { it in name }
        }
    }

    private companion object {
        const val TAG = "VaultEraser"
        const val CRASH_LOG = "last_crash.log"
        val COPY_MARKS = listOf(".corrupt-", ".encrypting", ".plaintext")
    }
}
