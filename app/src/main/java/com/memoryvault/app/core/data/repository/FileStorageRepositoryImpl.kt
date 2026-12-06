package com.memoryvault.app.core.data.repository

import android.content.Context
import android.net.Uri
import com.memoryvault.app.core.common.util.FileLimits
import com.memoryvault.app.core.common.util.FileNames
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores uploaded files locally, encrypted at rest with [FileCipher] (Tink streaming AEAD; the keyset is sealed by an
 * Android Keystore key). Files saved by earlier versions with androidx EncryptedFile are read the same way.
 */
@Singleton
class FileStorageRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : FileStorageRepository {

    private val storageDir: File by lazy {
        File(context.filesDir, STORAGE_DIR).apply { mkdirs() }
    }

    private val cipher = FileCipher(context)

    companion object {
        /** Where the encrypted files are kept, inside the app's files folder. */
        const val STORAGE_DIR = "stored_files"
    }

    override suspend fun copyUriToInternal(uri: Uri, filename: String): String = withContext(Dispatchers.IO) {
        val safeName = FileNames.safe(filename, fallback = "file")
        // The random part keeps two files saved in the same millisecond from colliding
        // (an existing file is never overwritten).
        val dest = File(storageDir, "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}_$safeName")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                cipher.openOutput(dest).use { output ->
                    FileLimits.copyCapped(input, output)
                }
            } ?: throw IllegalStateException("Cannot open URI: $uri")
            // To disk now: a phone that restarts by itself loses what is still in its write cache, and the item would then
            // point at a file of zeros (seen on a Galaxy S24 with its first firmware).
            RandomAccessFile(dest, "rw").use { it.fd.sync() }
        } catch (e: Exception) {
            // Don't leave a half-written encrypted file behind.
            runCatching { dest.delete() }
            throw e
        }
        dest.absolutePath
    }

    override suspend fun readFile(path: String): ByteArray = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.exists()) return@withContext ByteArray(0)
        // Let decrypt failures propagate — callers already treat readFile failures as
        // "unreadable" (runCatching/getOrNull); silently returning raw ciphertext as if
        // it were plaintext would hide real corruption (e.g. a lost Keystore key).
        cipher.openInput(file).use { it.readBytes() }
    }

    override suspend fun deleteFile(path: String) {
        withContext(Dispatchers.IO) {
            runCatching { File(path).delete() }
        }
    }


    override suspend fun getStorageUsed(): Long = withContext(Dispatchers.IO) {
        storageDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    override fun getFilesDir(): String = context.filesDir.absolutePath
}
