package com.memoryvault.app.ml.model

import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

class ModelDownloaderTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private val downloader = ModelDownloader()
    private val content = ByteArray(300_000) { (it % 251).toByte() }
    private lateinit var part: File

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        part = File(temp.root, "model.part")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun url() = server.url("/model.bin").toString()
    private fun body(bytes: ByteArray) = Buffer().write(bytes)

    @Test
    fun `a fresh download writes the whole file and remembers its version`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setHeader("ETag", "\"v1\"").setBody(body(content)))
        val progress = ArrayList<Int>()
        downloader.fetch(url(), part, content.size.toLong()) { progress.add(it) }
        assertArrayEquals(content, part.readBytes())
        assertEquals("\"v1\"", File(part.path + ModelDownloader.VALIDATOR_SUFFIX).readText())
        assertTrue(progress.isNotEmpty() && progress.all { it in 0..99 } && progress == progress.sorted())
        assertNull(server.takeRequest().getHeader("Range"))
    }

    @Test
    fun `a resumed download asks for the rest of the same version and appends it`() = runBlocking {
        part.writeBytes(content.copyOfRange(0, 100_000))
        File(part.path + ModelDownloader.VALIDATOR_SUFFIX).writeText("\"v1\"")
        server.enqueue(MockResponse().setResponseCode(206).setBody(body(content.copyOfRange(100_000, content.size))))
        downloader.fetch(url(), part, content.size.toLong())
        assertArrayEquals(content, part.readBytes())
        val request = server.takeRequest()
        assertEquals("bytes=100000-", request.getHeader("Range"))
        assertEquals("\"v1\"", request.getHeader("If-Range"))
    }

    @Test
    fun `when the file on the server changed it is downloaded whole, not joined to the old bytes`() = runBlocking {
        part.writeBytes(ByteArray(100_000) { 7 })
        File(part.path + ModelDownloader.VALIDATOR_SUFFIX).writeText("\"v1\"")
        // If-Range did not match: the server answers 200 with the new file.
        server.enqueue(MockResponse().setResponseCode(200).setHeader("ETag", "\"v2\"").setBody(body(content)))
        downloader.fetch(url(), part, content.size.toLong())
        assertArrayEquals(content, part.readBytes())
        assertEquals("\"v2\"", File(part.path + ModelDownloader.VALIDATOR_SUFFIX).readText())
    }

    @Test
    fun `a partial file that already holds everything is left as it is`() = runBlocking {
        part.writeBytes(content)
        server.enqueue(MockResponse().setResponseCode(416))
        downloader.fetch(url(), part, content.size.toLong())
        assertArrayEquals(content, part.readBytes())
    }

    @Test
    fun `an HTTP error is reported with its code`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        try {
            downloader.fetch(url(), part, content.size.toLong())
            fail("expected an error")
        } catch (e: UserFacingException) {
            assertEquals(UserMessage.DOWNLOAD_HTTP_ERROR, e.kind)
            assertEquals("503", e.detail)
        }
    }

    @Test
    fun `cancelling stops the transfer and nothing is written afterwards`() = runBlocking {
        val big = ByteArray(4_000_000) { 1 }
        // About 64 KB every 50 ms: the whole body would take seconds.
        server.enqueue(MockResponse().setResponseCode(200).setBody(body(big)).throttleBody(64 * 1024, 50, TimeUnit.MILLISECONDS))
        var reported = -1
        val job = launch(Dispatchers.IO) { downloader.fetch(url(), part, big.size.toLong()) { reported = it } }
        withTimeout(10_000) { while (reported < 1) delay(20) }
        withTimeout(2_000) { job.cancelAndJoin() } // stops within a buffer or two, not at the end of the body
        val sizeAtCancel = part.length()
        delay(300)
        assertEquals("no bytes may be written after cancellation", sizeAtCancel, part.length())
        assertTrue(sizeAtCancel < big.size)
    }

    @Test
    fun `discard removes the partial file and its version`() {
        part.writeBytes(ByteArray(10))
        val validator = File(part.path + ModelDownloader.VALIDATOR_SUFFIX).apply { writeText("x") }
        downloader.discard(part)
        assertFalse(part.exists())
        assertFalse(validator.exists())
    }
}
