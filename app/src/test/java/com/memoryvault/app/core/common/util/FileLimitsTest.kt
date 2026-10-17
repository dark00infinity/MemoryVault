package com.memoryvault.app.core.common.util

import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream

class FileLimitsTest {

    @Test
    fun `a file within the limit is copied whole`() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        assertEquals(data.size.toLong(), FileLimits.copyCapped(ByteArrayInputStream(data), out, maxBytes = 200_000))
        assertArrayEquals(data, out.toByteArray())
    }

    @Test
    fun `a file over the limit is refused and stops being read`() {
        var served = 0L
        // An endless source: the copy must give up by itself, not run until the storage is full.
        val endless = object : InputStream() {
            override fun read(): Int = 1.also { served++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int { served += len; return len }
        }
        val out = ByteArrayOutputStream()
        try {
            FileLimits.copyCapped(endless, out, maxBytes = 1_000_000)
            fail("expected the copy to be refused")
        } catch (e: UserFacingException) {
            assertEquals(UserMessage.FILE_TOO_LARGE, e.kind)
        }
        assertTrue("it stopped soon after the limit", served < 1_000_000 + 128 * 1024)
        assertTrue("and wrote no more than the limit", out.size() <= 1_000_000)
    }

    @Test
    fun `a file of exactly the limit is accepted`() {
        val out = ByteArrayOutputStream()
        assertEquals(1000L, FileLimits.copyCapped(ByteArrayInputStream(ByteArray(1000)), out, maxBytes = 1000))
    }

    @Test
    fun `an empty file copies as nothing`() {
        assertEquals(0L, FileLimits.copyCapped(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream(), maxBytes = 10))
    }

    @Test
    fun `the watched folder limit is the same as the manual one`() {
        assertEquals(FileLimits.MAX_FILE_BYTES, com.memoryvault.app.ml.storage.ScanPolicy.MAX_FILE_BYTES)
    }
}
