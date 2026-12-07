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

    // ---- retry after a bad moment ----

    private val waits = ArrayList<Long>()
    private val noWait: suspend (Long) -> Unit = { waits.add(it) }

    @Test
    fun `a server error is retried after a wait and the download then completes`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(MockResponse().setBody(body(content)))
        downloader.fetchWithRetry(url(), part, content.size.toLong(), pause = noWait)
        assertArrayEquals(content, part.readBytes())
        assertEquals("waits of 2 and 4 seconds", listOf(2L, 4L), waits)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `a missing file is not retried`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        try {
            downloader.fetchWithRetry(url(), part, content.size.toLong(), pause = noWait)
            fail("a 404 is final")
        } catch (e: UserFacingException) {
            assertEquals(UserMessage.DOWNLOAD_HTTP_ERROR, e.kind)
            assertEquals("404", e.detail)
        }
        assertTrue(waits.isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `it gives up after five retries`() = runBlocking {
        repeat(10) { server.enqueue(MockResponse().setResponseCode(500)) }
        try {
            downloader.fetchWithRetry(url(), part, content.size.toLong(), pause = noWait)
            fail("should give up")
        } catch (e: UserFacingException) {
            assertEquals("500", e.detail)
        }
        assertEquals(listOf(2L, 4L, 8L, 16L, 30L), waits)
        assertEquals(6, server.requestCount)
    }

    @Test
    fun `a connection that drops mid file resumes where it stopped`() = runBlocking {
        var first = true
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                if (first) {
                    first = false
                    // Promises the whole file, then the connection drops part way through the body.
                    return MockResponse().setBody(body(content)).setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                }
                // The retry asks for the rest with a Range header; serve exactly that part.
                val from = request.getHeader("Range")!!.removePrefix("bytes=").removeSuffix("-").toInt()
                return MockResponse().setResponseCode(206).setBody(body(content.copyOfRange(from, content.size)))
            }
        }
        downloader.fetchWithRetry(url(), part, content.size.toLong(), pause = noWait)
        assertArrayEquals(content, part.readBytes())
        assertEquals(1, waits.size)
        assertEquals("the second request resumed", 2, server.requestCount)
    }

    @Test
    fun `cancelling during the wait stops the retries`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setBody(body(content)))
        val job = launch(Dispatchers.IO) {
            downloader.fetchWithRetry(url(), part, content.size.toLong(), pause = { delay(60_000) })
        }
        withTimeout(5_000) { while (server.requestCount < 1) delay(20) }
        job.cancelAndJoin()
        assertEquals("no second request was made", 1, server.requestCount)
    }

    @Test
    fun `the waits grow and stop growing at thirty seconds`() {
        assertEquals(listOf(2L, 4L, 8L, 16L, 30L, 30L), (1..6).map { DownloadPolicy.backoffSeconds(it) })
        assertTrue(DownloadPolicy.isTransientHttp(408) && DownloadPolicy.isTransientHttp(429) && DownloadPolicy.isTransientHttp(503))
        assertFalse(DownloadPolicy.isTransientHttp(404) || DownloadPolicy.isTransientHttp(403) || DownloadPolicy.isTransientHttp(416))
    }

    @Test
    fun `slow connection detector ignores bursts before window elapses and flags sustained stalls`() {
        val policy = SlowConnectionPolicy(minBytesPerSecond = 100_000L, windowMs = 10_000L, maxReconnects = 3)
        val detector = SlowConnectionDetector(policy, startMs = 1_000L)
        assertFalse(detector.onBytesRead(1_000L, 5_000L))
        assertFalse(detector.onBytesRead(2_000L, 10_999L))
        assertTrue(detector.onBytesRead(1_000L, 11_000L))
    }

    @Test
    fun `fetchWithRetry reconnects a stalled resumable connection and finishes`() = runBlocking {
        var nowMs = 0L
        val fastDownloader = ModelDownloader(
            slowConnectionPolicy = SlowConnectionPolicy(minBytesPerSecond = 100_000_000L, windowMs = 5_000L, maxReconnects = 2),
            monotonicMs = {
                nowMs += 6_000L
                nowMs
            },
        )
        var requests = 0
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                requests++
                if (requests == 1) {
                    return MockResponse().setResponseCode(200).setHeader("ETag", "\"v1\"").setBody(body(content))
                }
                val from = request.getHeader("Range")!!.removePrefix("bytes=").removeSuffix("-").toInt()
                return MockResponse().setResponseCode(206).setBody(body(content.copyOfRange(from, content.size)))
            }
        }
        val slowWaits = ArrayList<Long>()
        // With maxReconnects=2, two slow sockets reconnect (1s each), then the 3rd attempt disables slow detection and finishes.
        fastDownloader.fetchWithRetry(url(), part, content.size.toLong(), pause = { slowWaits.add(it) })
        assertArrayEquals(content, part.readBytes())
        assertTrue("at least one slow reconnect occurred", requests >= 2)
        assertTrue("slow reconnects use 1s pause", slowWaits.all { it == 1L })
    }

    @Test
    fun `isOutOfStorage detects ENOSPC and full disk IOExceptions including nested causes`() {
        assertTrue(ModelDownloader.isOutOfStorage(java.io.IOException("write failed: ENOSPC (No space left on device)")))
        assertTrue(ModelDownloader.isOutOfStorage(java.io.IOException("outer", java.io.IOException("Disk full"))))
        assertFalse(ModelDownloader.isOutOfStorage(java.net.SocketTimeoutException("Read timed out")))
    }
}
