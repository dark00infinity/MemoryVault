package com.memoryvault.app.ml.model

import java.io.File
import java.security.MessageDigest

/** Pure decisions behind the model download, kept apart from networking so they can be tested. */
object DownloadPolicy {

    /** Extra free space required beyond the file itself (temporary files, the OS needs room too). */
    const val SPACE_MARGIN_BYTES = 256L * 1024 * 1024

    sealed interface Action {
        /** Server honoured the Range header: append to the partial file. */
        data object Resume : Action

        /** Server sent the whole file (no range support or nothing downloaded yet). */
        data object StartOver : Action

        /** The partial file already holds every byte; go straight to verification. */
        data object AlreadyComplete : Action

        /** The partial file is unusable (longer than the model, or the server disagrees). */
        data object DiscardAndRetry : Action

        data class Fail(val message: String) : Action
    }

    fun actionFor(httpCode: Int, existingBytes: Long, expectedBytes: Long): Action = when {
        httpCode == 416 ->
            if (existingBytes > 0 && existingBytes == expectedBytes) Action.AlreadyComplete
            else Action.DiscardAndRetry
        httpCode == 206 -> Action.Resume
        httpCode == 200 -> Action.StartOver
        else -> Action.Fail("Download failed (HTTP $httpCode)")
    }

    fun hasEnoughSpace(usableBytes: Long, existingBytes: Long, expectedBytes: Long): Boolean {
        val stillNeeded = (expectedBytes - existingBytes).coerceAtLeast(0L)
        return usableBytes >= stillNeeded + SPACE_MARGIN_BYTES
    }

    fun progressPercent(writtenBytes: Long, totalBytes: Long): Int {
        if (totalBytes <= 0) return 0
        return ((writtenBytes * 100) / totalBytes).toInt().coerceIn(0, 99)
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun gbLabel(bytes: Long): String = "%.1f".format(bytes / 1_073_741_824.0)
}
