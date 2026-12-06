package com.memoryvault.app.core.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.ml.ocr.ImageOrientation
import com.memoryvault.app.ml.ocr.ImageSizing
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Small pictures of saved photos for lists and headers. Reading a whole photo from the encrypted vault for every row would
 * be slow, so a picture is made once, kept encrypted like the file it comes from (a thumbnail is as personal as the photo),
 * and held in memory for the lists that are on screen. Items that are not pictures get none; screens show an icon.
 */
@Singleton
class ThumbnailStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val files: FileStorageRepository,
) {
    private val folder: File get() = File(context.filesDir, FOLDER).apply { mkdirs() }
    private val cipher by lazy { FileCipher(context) }
    private val recent = LruCache<String, Bitmap>(RECENT)

    /** At most two pictures are made at a time: each one reads and decodes a whole photo. */
    private val gate = Semaphore(2)

    /** The picture for [memory], or null when it is not an image or cannot be read. */
    suspend fun get(memory: MemoryItem): Bitmap? {
        if (memory.type != MemoryType.IMAGE || memory.localPath.isBlank()) return null
        synchronized(recent) { recent.get(memory.id) }?.let { return it }
        return withContext(Dispatchers.IO) {
            gate.withPermit {
                synchronized(recent) { recent.get(memory.id) }?.let { return@withPermit it }
                try {
                    val made = readStored(memory.id) ?: make(memory)
                    if (made != null) synchronized(recent) { recent.put(memory.id, made) }
                    made
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    /** Removes the picture of a deleted item. */
    fun delete(memoryId: String) {
        synchronized(recent) { recent.remove(memoryId) }
        File(folder, fileName(memoryId)).delete()
    }

    /** Removes every picture ("Delete all my data"). */
    fun deleteAll() {
        synchronized(recent) { recent.evictAll() }
        File(context.filesDir, FOLDER).deleteRecursively()
    }

    private fun fileName(memoryId: String) = "$memoryId.thumb"

    private fun readStored(memoryId: String): Bitmap? {
        val file = File(folder, fileName(memoryId))
        if (!file.isFile) return null
        return try {
            val bytes = cipher.openInput(file).use { it.readBytes() }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            // A picture that cannot be read (a lost key, a cut file) is made again.
            file.delete()
            null
        }
    }

    private suspend fun make(memory: MemoryItem): Bitmap? {
        val bytes = files.readFile(memory.localPath).takeIf { it.isNotEmpty() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply { inSampleSize = ImageSizing.sampleSizeAtLeast(bounds.outWidth, bounds.outHeight, SIDE * 2) }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val (width, height) = ImageSizing.scaledSize(decoded.width, decoded.height, SIDE)
        val scaled = if (width == decoded.width && height == decoded.height) decoded
        else Bitmap.createScaledBitmap(decoded, width, height, true).also { if (it !== decoded) decoded.recycle() }
        // The camera's recorded turn is applied here, so a portrait photo is not shown on its side.
        val upright = ImageOrientation.of(bytes).apply(scaled)
        store(memory.id, upright)
        return upright
    }

    private fun store(memoryId: String, bitmap: Bitmap) {
        val file = File(folder, fileName(memoryId))
        if (file.exists()) return
        try {
            val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }.toByteArray()
            cipher.openOutput(file).use { it.write(jpeg) }
        } catch (e: Exception) {
            file.delete()
        }
    }

    companion object {
        /** Where the pictures are kept, inside the app's files folder. */
        const val FOLDER = "thumbnails"
        private const val RECENT = 48
        private const val SIDE = 640
        private const val QUALITY = 80
    }
}
