package com.memoryvault.app.ml.storage

import com.memoryvault.app.core.domain.model.MemoryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextDecodingTest {

    @Test
    fun `plain text is decoded`() {
        assertEquals("Aman is my friend", TextDecoding.decodeCapped("Aman is my friend".toByteArray()))
    }

    @Test
    fun `empty input gives an empty string`() {
        assertEquals("", TextDecoding.decodeCapped(ByteArray(0)))
    }

    @Test
    fun `input over the limit is truncated`() {
        val bytes = ByteArray(10_000) { 'a'.code.toByte() }
        assertEquals(100, TextDecoding.decodeCapped(bytes, maxBytes = 100).length)
    }

    @Test
    fun `the default limit is two megabytes`() {
        val bytes = ByteArray(3 * 1024 * 1024) { 'a'.code.toByte() }
        assertEquals(TextDecoding.MAX_TEXT_BYTES, TextDecoding.decodeCapped(bytes).length)
    }

    @Test
    fun `a multi byte character cut by the limit does not throw`() {
        val bytes = "héllo".toByteArray() // 'é' is two bytes
        val text = TextDecoding.decodeCapped(bytes, maxBytes = 2)
        assertTrue(text.startsWith("h"))
    }

    @Test
    fun `a byte order mark is removed`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "text".toByteArray()
        assertEquals("text", TextDecoding.decodeCapped(bytes))
    }

    @Test
    fun `invalid utf8 does not throw`() {
        val text = TextDecoding.decodeCapped(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 'a'.code.toByte()))
        assertTrue(text.endsWith("a"))
    }

    @Test
    fun `non latin text survives`() {
        assertEquals("बिजली का बिल", TextDecoding.decodeCapped("बिजली का बिल".toByteArray()))
    }
}

class ScanPolicyTest {

    private val small = 100_000L

    @Test
    fun `images text and pdfs are ingested`() {
        assertTrue(ScanPolicy.shouldIngest("image/png", small))
        assertTrue(ScanPolicy.shouldIngest("image/jpeg", small))
        assertTrue(ScanPolicy.shouldIngest("text/plain", small))
        assertTrue(ScanPolicy.shouldIngest("application/pdf", small))
    }

    @Test
    fun `videos installers and archives are skipped`() {
        assertFalse(ScanPolicy.shouldIngest("video/mp4", small))
        assertFalse(ScanPolicy.shouldIngest("application/vnd.android.package-archive", small))
        assertFalse(ScanPolicy.shouldIngest("application/zip", small))
        assertFalse(ScanPolicy.shouldIngest("audio/mpeg", small))
    }

    @Test
    fun `unknown or missing types are skipped`() {
        assertFalse(ScanPolicy.shouldIngest(null, small))
        assertFalse(ScanPolicy.shouldIngest("", small))
        assertFalse(ScanPolicy.shouldIngest("application/octet-stream", small))
    }

    @Test
    fun `empty and oversized files are skipped`() {
        assertFalse(ScanPolicy.shouldIngest("image/png", 0))
        assertFalse(ScanPolicy.shouldIngest("image/png", -1))
        assertFalse(ScanPolicy.shouldIngest("image/png", ScanPolicy.MAX_FILE_BYTES + 1))
    }

    @Test
    fun `the size limit itself is allowed`() {
        assertTrue(ScanPolicy.shouldIngest("image/png", ScanPolicy.MAX_FILE_BYTES))
    }

    @Test
    fun `mime mapping`() {
        assertEquals(MemoryType.IMAGE, MemoryType.fromMime("image/webp"))
        assertEquals(MemoryType.PDF, MemoryType.fromMime("application/pdf"))
        assertEquals(MemoryType.TEXT, MemoryType.fromMime("text/csv"))
        assertEquals(MemoryType.OTHER, MemoryType.fromMime("application/json"))
        assertEquals(MemoryType.OTHER, MemoryType.fromMime(null))
    }
}
