package com.memoryvault.app.core.data

import com.memoryvault.app.core.data.backup.BackupCodec
import com.memoryvault.app.core.data.backup.BackupException
import com.memoryvault.app.core.data.backup.BackupItem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class BackupCodecTest {

    // Few iterations: the point here is the format, not the cost of guessing a passphrase.
    private val iterations = 1_000
    private val passphrase = "correct horse battery staple".toCharArray()

    private fun item(id: String, size: Int = 100) = BackupItem(
        id = id, filename = "$id.pdf", title = "Title $id", mimeType = "application/pdf", tags = listOf("bill", "home"),
        userNote = "note \u00E9\u0928\u094B\u091F", ocrText = "ocr $id", extractedText = "text $id", capturedDate = 1_700_000_000_000, uploadDate = 1_700_000_100_000,
        origin = "CAPTURED", type = "PDF", content = ByteArray(size).also { java.util.Random(id.hashCode().toLong()).nextBytes(it) },
    )

    private fun backup(vararg items: BackupItem, secret: CharArray = passphrase): ByteArray {
        val out = ByteArrayOutputStream()
        BackupCodec.write(out, secret, items.asSequence(), iterations)
        return out.toByteArray()
    }

    private fun restore(bytes: ByteArray, secret: CharArray = passphrase): List<BackupItem> {
        val items = ArrayList<BackupItem>()
        BackupCodec.read(ByteArrayInputStream(bytes), secret) { items.add(it) }
        return items
    }

    private fun failureOf(block: () -> Unit): BackupException {
        try {
            block()
        } catch (e: BackupException) {
            return e
        }
        fail("expected a BackupException")
        throw IllegalStateException()
    }

    @Test
    fun `items come back exactly as they went in`() {
        val original = listOf(item("a", 100), item("b", 40_000), item("c", 0))
        val back = restore(backup(*original.toTypedArray()))
        assertEquals(original.map { it.id }, back.map { it.id })
        for ((before, after) in original.zip(back)) {
            assertEquals(before.filename, after.filename)
            assertEquals(before.title, after.title)
            assertEquals(before.tags, after.tags)
            assertEquals(before.userNote, after.userNote)
            assertEquals(before.ocrText, after.ocrText)
            assertEquals(before.capturedDate, after.capturedDate)
            assertEquals(before.origin, after.origin)
            assertArrayEquals(before.content, after.content)
        }
    }

    @Test
    fun `an empty vault makes a valid backup`() {
        assertTrue(restore(backup()).isEmpty())
    }

    @Test
    fun `a wrong passphrase is refused`() {
        val bytes = backup(item("a"))
        val e = failureOf { restore(bytes, "wrong".toCharArray()) }
        assertEquals(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, e.reason)
    }

    @Test
    fun `the content is not readable without the passphrase`() {
        val bytes = backup(item("a", 5_000))
        val text = String(bytes, Charsets.ISO_8859_1)
        assertFalse(text.contains("Title a"))
        assertFalse(text.contains("manifest"))
        assertTrue(bytes.size > 5_000)
    }

    @Test
    fun `two backups of the same vault differ, because the salt is fresh`() {
        val a = backup(item("a"))
        val b = backup(item("a"))
        assertFalse(a.contentEquals(b))
    }

    @Test
    fun `a changed byte is detected`() {
        val bytes = backup(item("a", 20_000)).also { it[it.size / 2] = (it[it.size / 2].toInt() xor 0x01).toByte() }
        val e = failureOf { restore(bytes) }
        assertEquals(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, e.reason)
    }

    @Test
    fun `a changed header is detected`() {
        // The header is bound to the encryption, so a changed salt or iteration count cannot be slipped in.
        val bytes = backup(item("a")).also { it[10] = (it[10].toInt() xor 0x01).toByte() }
        val e = failureOf { restore(bytes) }
        assertEquals(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, e.reason)
    }

    @Test
    fun `a file cut short is refused`() {
        val bytes = backup(item("a", 30_000))
        for (cut in listOf(bytes.size - 1, bytes.size / 2, 30, 10, 3)) {
            val e = failureOf { restore(bytes.copyOf(cut)) }
            assertTrue("cut at $cut: ${e.reason}", e.reason in setOf(BackupException.Reason.TRUNCATED, BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, BackupException.Reason.NOT_A_BACKUP))
        }
    }

    @Test
    fun `a file that is not a backup is refused`() {
        assertEquals(BackupException.Reason.NOT_A_BACKUP, failureOf { restore("PK\u0003\u0004 this is some other file".toByteArray()) }.reason)
        assertEquals(BackupException.Reason.NOT_A_BACKUP, failureOf { restore(ByteArray(0)) }.reason)
    }

    @Test
    fun `a backup from a newer version is named as such`() {
        val bytes = backup(item("a")).also { it[4] = (BackupCodec.VERSION + 1).toByte() }
        assertEquals(BackupException.Reason.NEWER_VERSION, failureOf { restore(bytes) }.reason)
    }

    @Test
    fun `an absurd iteration count in the header is not followed`() {
        val bytes = backup(item("a")).also {
            // iterations are the 4 bytes after magic (4) + version (1) + salt (16)
            it[21] = 0x7f; it[22] = 0xff.toByte(); it[23] = 0xff.toByte(); it[24] = 0xff.toByte()
        }
        assertEquals(BackupException.Reason.NOT_A_BACKUP, failureOf { restore(bytes) }.reason)
    }

    @Test
    fun `an empty passphrase is refused when writing`() {
        try {
            backup(item("a"), secret = CharArray(0))
            fail("must refuse")
        } catch (expected: IllegalArgumentException) {
        }
    }

    @Test
    fun `the default cost is the recommended one`() {
        assertEquals(600_000, BackupCodec.DEFAULT_ITERATIONS)
    }
}
