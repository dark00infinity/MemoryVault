package com.memoryvault.app.feature_upload

import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkManager
import com.memoryvault.app.R
import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryOrigin
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.MemoryRepository
import com.memoryvault.app.ml.storage.FileProcessingWorker
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * The "Share to MemoryVault" entry of the Android share sheet: a screenshot, photo, PDF or piece of text sent from
 * another app is saved without opening the app. It shows nothing of the vault, so it also works while the app lock is on,
 * and it is refused while the app runs on its recovery database (see [DatabaseSafety.runningOnRecovery]).
 */
@AndroidEntryPoint
class ShareReceiverActivity : ComponentActivity() {

    @Inject lateinit var fileStorage: FileStorageRepository
    @Inject lateinit var memoryRepository: MemoryRepository
    @Inject lateinit var workManager: WorkManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (DatabaseSafety.runningOnRecovery) {
            toast(getString(UserMessage.RECOVERY_MODE_READ_ONLY.res))
            finish()
            return
        }
        val items = ShareIntents.parse(
            intent,
            ownAuthorityPrefix = packageName,
            typeOf = { runCatching { contentResolver.getType(it) }.getOrNull() },
            nameOf = { uri ->
                runCatching {
                    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull()
            },
        )
        if (items.isEmpty()) {
            toast(getString(R.string.share_nothing))
            finish()
            return
        }
        lifecycleScope.launch {
            var saved = 0
            var failure: UserMessage? = null
            for (item in items) {
                try {
                    save(item)
                    saved++
                } catch (e: UserFacingException) {
                    failure = e.kind
                } catch (e: Exception) {
                    failure = UserMessage.UPLOAD_FAILED
                }
            }
            when {
                saved > 0 -> toast(getString(R.string.share_saved))
                failure != null -> toast(getString(failure.res))
            }
            finish()
        }
    }

    private suspend fun save(item: SharedItem) {
        when (item) {
            is SharedItem.File -> create(item.uri, item.filename, item.mimeType, MemoryOrigin.SHARED)
            is SharedItem.Text -> {
                // Text goes through a short-lived file in the private cache so that it is encrypted into the vault like any other item.
                val stamp = SimpleDateFormat("d MMM yyyy HH.mm", Locale.getDefault()).format(Date())
                val temp = withContext(Dispatchers.IO) { File.createTempFile("shared_", ".txt", cacheDir).apply { writeText(item.text) } }
                try {
                    create(android.net.Uri.fromFile(temp), "Note $stamp.txt", "text/plain", MemoryOrigin.NOTE, title = item.text.lineSequence().first().trim().take(60))
                } finally {
                    temp.delete()
                }
            }
        }
    }

    private suspend fun create(uri: android.net.Uri, filename: String, mimeType: String, origin: MemoryOrigin, title: String? = null) {
        val localPath = fileStorage.copyUriToInternal(uri, filename)
        val memory = MemoryItem(
            filename = filename,
            title = title?.ifBlank { null } ?: filename.substringBeforeLast("."),
            mimeType = mimeType,
            size = File(localPath).length(),
            localPath = localPath,
            status = MemoryStatus.PROCESSING,
            type = MemoryType.fromMime(mimeType),
            origin = origin,
        )
        val id = memoryRepository.insertMemory(memory)
        FileProcessingWorker.enqueue(workManager, id)
    }

    private fun toast(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
}
