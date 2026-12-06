package com.memoryvault.app

import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.repository.FileCipher
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Files saved by earlier versions (androidx EncryptedFile) must still open with FileCipher, and the other way round, so
 * that nothing the person saved has to be converted and a downgrade does not lose anything. Uses the app's own keys
 * (the same keyset as the stored files) and its own folder.
 */
@RunWith(AndroidJUnit4::class)
class FileCipherCompatibilityTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "cipher-test").apply { deleteRecursively(); mkdirs() }
    private val cipher = FileCipher(context)

    @After
    fun clean() {
        folder.deleteRecursively()
    }

    private val data = ByteArray(40_000) { (it * 31 + 7).toByte() } // several 4 KB segments

    private fun legacy(file: File): EncryptedFile = EncryptedFile.Builder(
        context, file,
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
    ).build()

    @Test
    fun a_file_saved_by_the_old_library_is_read_by_FileCipher() {
        val file = File(folder, "old_style.bin")
        legacy(file).openFileOutput().use { it.write(data) }
        assertArrayEquals(data, cipher.openInput(file).use { it.readBytes() })
    }

    @Test
    fun a_file_saved_by_FileCipher_is_read_by_the_old_library() {
        val file = File(folder, "new_style.bin")
        cipher.openOutput(file).use { it.write(data) }
        assertArrayEquals(data, legacy(file).openFileInput().use { it.readBytes() })
    }

    @Test
    fun the_file_is_not_plaintext() {
        val file = File(folder, "secret.txt")
        cipher.openOutput(file).use { it.write("Home wifi password mango-sunset-42".toByteArray()) }
        assertTrue(!String(file.readBytes(), Charsets.ISO_8859_1).contains("mango-sunset"))
    }

    @Test
    fun a_renamed_file_no_longer_decrypts() {
        val file = File(folder, "original.bin")
        cipher.openOutput(file).use { it.write(data) }
        val moved = File(folder, "moved.bin")
        assertTrue(file.renameTo(moved))
        try {
            cipher.openInput(moved).use { it.readBytes() }
            fail("a file bound to another name must not decrypt")
        } catch (expected: java.io.IOException) {
        }
    }

    @Test
    fun a_changed_file_is_detected() {
        val file = File(folder, "tamper.bin")
        cipher.openOutput(file).use { it.write(data) }
        val bytes = file.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 0x55).toByte()
        file.writeBytes(bytes)
        try {
            cipher.openInput(file).use { it.readBytes() }
            fail("a changed byte must be detected")
        } catch (expected: java.io.IOException) {
        }
    }

    @Test
    fun an_existing_file_is_never_overwritten() {
        val file = File(folder, "exists.bin").apply { writeText("keep") }
        try {
            cipher.openOutput(file)
            fail("must refuse")
        } catch (expected: IllegalArgumentException) {
        }
        assertEquals("keep", file.readText())
    }

    @Test
    fun every_file_the_app_has_stored_still_opens() {
        val stored = File(context.filesDir, "stored_files").listFiles().orEmpty().filter { it.isFile }
        var opened = 0
        for (file in stored) {
            cipher.openInput(file).use { it.readBytes() }
            opened++
        }
        assertEquals(stored.size, opened)
    }
}
