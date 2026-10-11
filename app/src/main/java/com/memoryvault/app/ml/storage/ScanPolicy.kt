package com.memoryvault.app.ml.storage

import com.memoryvault.app.core.domain.model.MemoryType

/**
 * Which files the folder watcher copies into the vault. Watched folders such as Downloads hold
 * videos, installers and archives; copying and encrypting those would fill the phone's storage
 * for nothing, since only text, images and PDFs can be searched.
 */
object ScanPolicy {

    const val MAX_FILE_BYTES = 25L * 1024 * 1024

    fun shouldIngest(mimeType: String?, sizeBytes: Long): Boolean {
        if (sizeBytes <= 0 || sizeBytes > MAX_FILE_BYTES) return false
        return MemoryType.fromMime(mimeType) != MemoryType.OTHER
    }
}
