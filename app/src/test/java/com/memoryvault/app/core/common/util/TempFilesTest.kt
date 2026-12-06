package com.memoryvault.app.core.common.util

import android.content.Context
import android.os.Environment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
// A plain Application: the real one sweeps these folders on its own at start, which would race with the test's files.
@Config(sdk = [34], application = android.app.Application::class)
class TempFilesTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis()
    private val old = now - TempFiles.MAX_AGE_MILLIS - 60_000

    private fun file(dir: File, name: String, modified: Long) =
        File(dir.apply { mkdirs() }, name).apply { writeText("x"); setLastModified(modified) }

    @Test
    fun `camera files live in the private cache`() {
        val photo = TempFiles.newCameraFile(context)
        assertTrue(photo.path.startsWith(context.cacheDir.path))
        assertTrue(photo.name.startsWith("camera_") && photo.name.endsWith(".jpg"))
    }

    @Test
    fun `old leftovers are removed and recent or unrelated files are kept`() {
        val cameraDir = File(context.cacheDir, "camera")
        val oldPhoto = file(cameraDir, "camera_1.jpg", old)
        val newPhoto = file(cameraDir, "camera_2.jpg", now) // the camera may have just written it
        val oldPdf = file(context.cacheDir, "pdf_123.pdf", old)
        val other = file(context.cacheDir, "model_cache.bin", old)
        val legacyDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)!!
        val legacyPhoto = file(legacyDir, "camera_0.jpg", old)

        assertEquals(3, TempFiles.sweep(context, now))
        assertFalse(oldPhoto.exists())
        assertFalse(oldPdf.exists())
        assertFalse(legacyPhoto.exists())
        assertTrue(newPhoto.exists())
        assertTrue(other.exists())
    }
}
