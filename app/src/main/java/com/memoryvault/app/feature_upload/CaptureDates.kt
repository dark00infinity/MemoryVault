package com.memoryvault.app.feature_upload

import android.content.ContentResolver
import android.media.ExifInterface
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Resolves the real capture or modification timestamp of an imported file (EXIF DateTimeOriginal for
 * photos, MediaStore DATE_TAKEN, provider last-modified, or camera/screenshot timestamp) so manual
 * uploads and share-sheet imports retain their true chronological order instead of defaulting to upload time.
 */
object CaptureDates {

    fun resolve(
        contentResolver: ContentResolver,
        uri: Uri,
        mimeType: String,
        filename: String = "",
        fallbackMillis: Long = System.currentTimeMillis(),
    ): Long {
        if (mimeType.startsWith("image/")) {
            exifTimestamp(contentResolver, uri)?.let { return it }
        }
        providerTimestamp(contentResolver, uri)?.let { return it }
        filenameTimestamp(filename)?.let { return it }
        return fallbackMillis
    }

    internal fun exifTimestamp(contentResolver: ContentResolver, uri: Uri): Long? = runCatching {
        contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                ?: return@use null
            parseExifDate(raw)
        }
    }.getOrNull()

    internal fun parseExifDate(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val fmt = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getDefault()
        }
        return runCatching { fmt.parse(trimmed)?.time }.getOrNull()?.takeIf { it > 0L }
    }

    internal fun filenameTimestamp(filename: String): Long? {
        val match = FILENAME_STAMP.find(filename) ?: return null
        val (ymd, hms) = match.destructured
        val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getDefault()
        }
        return runCatching { fmt.parse("${ymd}_$hms")?.time }.getOrNull()?.takeIf { it > 0L }
    }

    private fun providerTimestamp(contentResolver: ContentResolver, uri: Uri): Long? {
        val columns = arrayOf(
            MediaStore.MediaColumns.DATE_TAKEN,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        for (column in columns) {
            val value = runCatching {
                contentResolver.query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
                }
            }.getOrNull()
            if (value != null && value > 0L) return value
        }
        return File(uri.path.orEmpty()).takeIf { uri.scheme == "file" && it.exists() }?.lastModified()?.takeIf { it > 0L }
    }

    private val FILENAME_STAMP = Regex("""(?:^|_)(\d{8})_(\d{6})(?:_|\.)""")
}
