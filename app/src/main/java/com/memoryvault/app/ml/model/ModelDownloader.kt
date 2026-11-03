package com.memoryvault.app.ml.model

import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Downloads one model file into a partial file, resuming where an earlier attempt stopped. Shared by the language model
 * and the search model.
 *
 * Cancelling the calling coroutine stops the transfer within one buffer: the read loop checks for cancellation after
 * every read, and leaving the loop closes the connection. A resumed request carries the server's validator (ETag or
 * Last-Modified) as If-Range, so if the file on the server has changed the server sends it whole and the old bytes are
 * replaced rather than joined to new ones. Checking the result (size, SHA-256) is the caller's job.
 */
class ModelDownloader(private val client: OkHttpClient = defaultClient()) {

    /**
     * Fills [part] with the file at [url], appending to what it already holds when the server allows it. Calls
     * [onProgress] with 0 to 99 as bytes arrive. Returns normally when the body has been read completely; throws
     * [UserFacingException] for HTTP errors and short bodies.
     */
    suspend fun fetch(url: String, part: File, expectedSize: Long, onProgress: (Int) -> Unit = {}) = withContext(Dispatchers.IO) {
        val validatorFile = File(part.path + VALIDATOR_SUFFIX)
        var existing = if (part.exists()) part.length() else 0L
        val validator = validatorFile.takeIf { existing > 0 && it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
        val request = Request.Builder()
            .url(url)
            .apply {
                if (existing > 0) {
                    header("Range", "bytes=$existing-")
                    if (validator != null) header("If-Range", validator)
                }
            }
            .build()

        client.newCall(request).execute().use { response ->
            val resumed = when (val action = DownloadPolicy.actionFor(response.code, existing, expectedSize)) {
                DownloadPolicy.Action.AlreadyComplete -> return@withContext
                DownloadPolicy.Action.DiscardAndRetry -> {
                    part.delete()
                    validatorFile.delete()
                    throw UserFacingException(UserMessage.DOWNLOAD_RESTARTED)
                }
                is DownloadPolicy.Action.Fail ->
                    throw UserFacingException(UserMessage.DOWNLOAD_HTTP_ERROR, action.httpCode.toString())
                DownloadPolicy.Action.Resume -> true
                DownloadPolicy.Action.StartOver -> false
            }
            val body = response.body ?: throw UserFacingException(UserMessage.DOWNLOAD_EMPTY)
            if (!resumed) {
                existing = 0L
                // A fresh start: remember what identifies this version of the file, for resuming it later.
                val identity = response.header("ETag") ?: response.header("Last-Modified")
                if (identity != null) validatorFile.writeText(identity) else validatorFile.delete()
            }
            val total = existing + body.contentLength()

            FileOutputStream(part, resumed).use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    var written = existing
                    var lastProgress = -1
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) {
                            val progress = DownloadPolicy.progressPercent(written, total)
                            if (progress != lastProgress) {
                                lastProgress = progress
                                onProgress(progress)
                            }
                        }
                    }
                    if (body.contentLength() > 0 && written < total) {
                        throw UserFacingException(UserMessage.DOWNLOAD_INTERRUPTED)
                    }
                }
            }
        }
    }

    /**
     * [fetch] that survives a bad moment on the network: a timeout, a dropped connection, or an answer that means "try
     * again" (408, 429, 5xx) is followed by a wait of 2, 4, 8, 16 and 30 seconds and another request, which resumes
     * where the partial file stopped. Anything else (a 404, a short body that is not the connection's fault, a full disk)
     * is thrown at once, and so is cancellation. Gives up after [DownloadPolicy.MAX_RETRIES] retries.
     */
    suspend fun fetchWithRetry(
        url: String,
        part: File,
        expectedSize: Long,
        pause: suspend (Long) -> Unit = { seconds -> kotlinx.coroutines.delay(seconds * 1_000) },
        onProgress: (Int) -> Unit = {},
    ) {
        var attempt = 0
        while (true) {
            try {
                fetch(url, part, expectedSize, onProgress)
                return
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isTransient(e) || attempt >= DownloadPolicy.MAX_RETRIES) throw e
                attempt++
                pause(DownloadPolicy.backoffSeconds(attempt))
            }
        }
    }

    private fun isTransient(e: Exception): Boolean = when (e) {
        is UserFacingException -> when (e.kind) {
            UserMessage.DOWNLOAD_HTTP_ERROR -> e.detail?.toIntOrNull()?.let { DownloadPolicy.isTransientHttp(it) } == true
            // The body stopped early or the file changed on the server: the next request resumes or starts over.
            UserMessage.DOWNLOAD_INTERRUPTED, UserMessage.DOWNLOAD_RESTARTED -> true
            else -> false
        }
        is java.io.IOException -> true
        else -> false
    }

    /** Removes the partial file and what was remembered about it. */
    fun discard(part: File) {
        part.delete()
        File(part.path + VALIDATOR_SUFFIX).delete()
    }

    companion object {
        private const val BUFFER_BYTES = 64 * 1024
        internal const val VALIDATOR_SUFFIX = ".validator"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
