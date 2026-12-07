package com.memoryvault.app.core.common.util

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * Plaintext copies the app makes for a moment: a photo from the in-app camera or a piece of shared text before it is
 * encrypted into the vault, an item being imported from a backup, and a PDF that the page renderer needs as a real file. Each is deleted as soon as it has been used; [sweep] removes the
 * ones a stopped process left behind.
 */
object TempFiles {

    private const val CAMERA_DIR = "camera"
    private const val CAMERA_PREFIX = "camera_"
    const val PDF_PREFIX = "pdf_"
    const val SHARED_PREFIX = "shared_"
    const val IMPORT_PREFIX = "import_"

    /** Older than this, a temporary file is certainly not in use: a photo being taken or a PDF being read is minutes old at most. */
    const val MAX_AGE_MILLIS = 60 * 60 * 1000L

    /** A new file in the private cache for the camera app to write a photo into (shared through the FileProvider). */
    fun newCameraFile(context: Context): File {
        val dir = File(context.cacheDir, CAMERA_DIR).apply { mkdirs() }
        return File(dir, "$CAMERA_PREFIX${System.currentTimeMillis()}.jpg")
    }

    /** Deletes the leftovers; returns how many. Earlier versions put camera photos in external app storage, so that is cleaned too. */
    fun sweep(context: Context, now: Long = System.currentTimeMillis()): Int {
        val places = listOfNotNull(
            File(context.cacheDir, CAMERA_DIR) to CAMERA_PREFIX,
            File(context.cacheDir, "shared") to "share_",
            context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)?.let { it to CAMERA_PREFIX },
            context.cacheDir to PDF_PREFIX,
            context.cacheDir to SHARED_PREFIX,
            context.cacheDir to IMPORT_PREFIX,
        )
        return places.sumOf { (dir, prefix) -> stale(dir, prefix, now).count { it.delete() } }
    }

    /** The files in [dir] whose name starts with [prefix] and that were last written more than [MAX_AGE_MILLIS] before [now]. */
    fun stale(dir: File, prefix: String, now: Long): List<File> =
        dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(prefix) && now - it.lastModified() > MAX_AGE_MILLIS }
            .orEmpty()
}
