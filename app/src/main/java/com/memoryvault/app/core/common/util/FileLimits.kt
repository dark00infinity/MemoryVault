package com.memoryvault.app.core.common.util

import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import java.io.InputStream
import java.io.OutputStream

/**
 * How big a file the vault takes in. A file is read into memory to be searched, so one of several
 * hundred megabytes would run the phone out of memory; the limit is the same for files picked by hand
 * and for files found in watched folders.
 */
object FileLimits {

    const val MAX_FILE_BYTES = 25L * 1024 * 1024

    /**
     * Copies [input] to [output] and stops with [UserMessage.FILE_TOO_LARGE] as soon as more than
     * [maxBytes] have been read, so a file whose size is not known beforehand (or is reported wrongly)
     * cannot fill the storage. Returns the number of bytes copied.
     */
    fun copyCapped(input: InputStream, output: OutputStream, maxBytes: Long = MAX_FILE_BYTES): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw UserFacingException(UserMessage.FILE_TOO_LARGE)
            output.write(buffer, 0, read)
        }
        return total
    }
}
