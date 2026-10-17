package com.memoryvault.app.core.data.repository

import android.content.Context
import android.net.Uri
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import com.memoryvault.app.core.common.util.FileLimits
import com.memoryvault.app.core.common.util.FileNames
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores uploaded files locally using EncryptedFile for at-rest encryption.
 * All files are encrypted with the Android Keystore-backed master key.
 */
@Singleton
class FileStorageRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : FileStorageRepository {

    private val storageDir: File by lazy {
        File(context.filesDir, "stored_files").apply { mkdirs() }
    }

    private val masterKey: MasterKey by lazy {
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
    }

    override suspend fun copyUriToInternal(uri: Uri, filename: String): String = withContext(Dispatchers.IO) {
        val safeName = FileNames.safe(filename, fallback = "file")
        // The random part keeps two files saved in the same millisecond from colliding
        // (EncryptedFile refuses to overwrite an existing file).
        val dest = File(storageDir, "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}_$safeName")
        // Use EncryptedFile to write the file securely
        val encryptedFile = EncryptedFile.Builder(
            context,
            dest,
            masterKey,
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
        ).build()
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                encryptedFile.openFileOutput().use { output ->
                    FileLimits.copyCapped(input, output)
                }
            } ?: throw IllegalStateException("Cannot open URI: $uri")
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
        val encryptedFile = EncryptedFile.Builder(
            context,
            file,
            masterKey,
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
        ).build()
        // Let decrypt failures propagate — callers already treat readFile failures as
        // "unreadable" (runCatching/getOrNull); silently returning raw ciphertext as if
        // it were plaintext would hide real corruption (e.g. a lost Keystore key).
        encryptedFile.openFileInput().use { it.readBytes() }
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
