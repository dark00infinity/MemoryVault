package com.memoryvault.app.ml.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadPolicyTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val total = 3_106_738_272L

    // ---- response handling ----

    @Test
    fun `206 resumes`() {
        assertEquals(DownloadPolicy.Action.Resume, DownloadPolicy.actionFor(206, 1_000, total))
    }

    @Test
    fun `200 starts over even when part of the file exists`() {
        assertEquals(DownloadPolicy.Action.StartOver, DownloadPolicy.actionFor(200, 1_000, total))
        assertEquals(DownloadPolicy.Action.StartOver, DownloadPolicy.actionFor(200, 0, total))
    }

    @Test
    fun `416 with a complete partial file goes straight to verification`() {
        assertEquals(DownloadPolicy.Action.AlreadyComplete, DownloadPolicy.actionFor(416, total, total))
    }

    @Test
    fun `416 with an incomplete or oversized partial file discards it`() {
        assertEquals(DownloadPolicy.Action.DiscardAndRetry, DownloadPolicy.actionFor(416, total - 1, total))
        assertEquals(DownloadPolicy.Action.DiscardAndRetry, DownloadPolicy.actionFor(416, total + 5, total))
        assertEquals(DownloadPolicy.Action.DiscardAndRetry, DownloadPolicy.actionFor(416, 0, total))
    }

    @Test
    fun `error codes fail with the code in the message`() {
        for (code in listOf(301, 400, 401, 403, 404, 429, 500, 502, 503)) {
            val action = DownloadPolicy.actionFor(code, 0, total)
            assertTrue("code $code", action is DownloadPolicy.Action.Fail)
            assertTrue((action as DownloadPolicy.Action.Fail).message.contains(code.toString()))
        }
    }

    // ---- free space ----

    @Test
    fun `enough space needs the missing bytes plus the margin`() {
        val needed = total + DownloadPolicy.SPACE_MARGIN_BYTES
        assertTrue(DownloadPolicy.hasEnoughSpace(needed, 0, total))
        assertFalse(DownloadPolicy.hasEnoughSpace(needed - 1, 0, total))
    }

    @Test
    fun `a partial download lowers the space needed`() {
        val half = total / 2
        assertTrue(DownloadPolicy.hasEnoughSpace(total - half + DownloadPolicy.SPACE_MARGIN_BYTES, half, total))
        assertFalse(DownloadPolicy.hasEnoughSpace(total - half, half, total))
    }

    @Test
    fun `a complete or oversized partial file still needs the margin`() {
        assertTrue(DownloadPolicy.hasEnoughSpace(DownloadPolicy.SPACE_MARGIN_BYTES, total, total))
        assertTrue(DownloadPolicy.hasEnoughSpace(DownloadPolicy.SPACE_MARGIN_BYTES, total + 1, total))
        assertFalse(DownloadPolicy.hasEnoughSpace(0, total, total))
    }

    @Test
    fun `no space at all is never enough`() {
        assertFalse(DownloadPolicy.hasEnoughSpace(0, 0, total))
    }

    // ---- progress ----

    @Test
    fun `progress is clamped to 0 through 99`() {
        assertEquals(0, DownloadPolicy.progressPercent(0, total))
        assertEquals(50, DownloadPolicy.progressPercent(total / 2, total))
        assertEquals(99, DownloadPolicy.progressPercent(total, total))
        assertEquals(99, DownloadPolicy.progressPercent(total * 2, total))
        assertEquals(0, DownloadPolicy.progressPercent(-5, total))
    }

    @Test
    fun `progress with an unknown total is zero`() {
        assertEquals(0, DownloadPolicy.progressPercent(1_000, 0))
        assertEquals(0, DownloadPolicy.progressPercent(1_000, -1))
    }

    @Test
    fun `progress does not overflow for multi gigabyte files`() {
        assertEquals(65, DownloadPolicy.progressPercent(2_050_000_000L, total))
    }

    // ---- integrity check ----

    @Test
    fun `sha256 of known content`() {
        val file = tmp.newFile().apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", DownloadPolicy.sha256Hex(file))
    }

    @Test
    fun `sha256 of an empty file`() {
        val file = tmp.newFile()
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", DownloadPolicy.sha256Hex(file))
    }

    @Test
    fun `sha256 reads files larger than its buffer`() {
        val file = tmp.newFile()
        file.outputStream().use { out ->
            val block = ByteArray(1024 * 1024) { (it % 251).toByte() }
            repeat(5) { out.write(block) }
        }
        val first = DownloadPolicy.sha256Hex(file)
        assertEquals(64, first.length)
        assertEquals(first, DownloadPolicy.sha256Hex(file))
    }

    @Test
    fun `a single flipped byte changes the hash`() {
        val a = tmp.newFile().apply { writeBytes(ByteArray(10_000) { 7 }) }
        val b = tmp.newFile().apply { writeBytes(ByteArray(10_000) { 7 }.also { it[9_999] = 8 }) }
        assertFalse(DownloadPolicy.sha256Hex(a) == DownloadPolicy.sha256Hex(b))
    }

    @Test(expected = java.io.IOException::class)
    fun `a missing file is an error`() {
        DownloadPolicy.sha256Hex(File(tmp.root, "does-not-exist"))
    }

    // ---- labels ----

    @Test
    fun `gb label has one decimal`() {
        assertEquals("2.9", DownloadPolicy.gbLabel(total))
        assertEquals("0.0", DownloadPolicy.gbLabel(0))
    }
}
