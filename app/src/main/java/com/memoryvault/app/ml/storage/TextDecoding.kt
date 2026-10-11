package com.memoryvault.app.ml.storage

/** Limits for plain-text files so one enormous file cannot exhaust memory while indexing. */
object TextDecoding {

    const val MAX_TEXT_BYTES = 2 * 1024 * 1024

    /**
     * Decodes [bytes] as UTF-8, reading at most [maxBytes]. A multi-byte character cut by the
     * limit becomes a replacement character instead of failing. A UTF-8 byte order mark is dropped.
     */
    fun decodeCapped(bytes: ByteArray, maxBytes: Int = MAX_TEXT_BYTES): String {
        if (bytes.isEmpty()) return ""
        val length = minOf(bytes.size, maxBytes)
        val text = bytes.decodeToString(0, length)
        return text.removePrefix("\uFEFF")
    }
}
