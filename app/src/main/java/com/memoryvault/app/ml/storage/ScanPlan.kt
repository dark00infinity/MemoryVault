package com.memoryvault.app.ml.storage

/** One row of a watched folder, as the document provider lists it (one query for the whole folder). */
data class FolderEntry(
    val documentId: String,
    val name: String?,
    val mimeType: String?,
    val sizeBytes: Long,
    /** Milliseconds; 0 when the provider does not say. */
    val lastModified: Long,
)

/** What one pass over a folder should do. */
data class ScanBatch(
    /** The files to copy in this run: new ones oldest first, then those being tried again. */
    val files: List<FolderEntry>,
    /** More files are waiting than this run takes; a further run is queued. */
    val moreWaiting: Boolean,
    /** Where the next scan of this folder may start looking: files not modified since then need no attention. */
    val nextCutoff: Long,
)

/**
 * Decides which files of a watched folder to take, from the folder listing alone. Looking at every file of a large
 * Screenshots folder every 15 minutes used to cost one provider query per property per file, and the first scan queued
 * thousands of encrypted copies and recognition jobs at once.
 */
object ScanPlan {

    /** At most this many files are taken per run; the rest wait for the next one. */
    const val MAX_PER_RUN = 50

    const val DIRECTORY = "vnd.android.document/directory"

    /** The files worth a closer look: not folders, changed since [lastScan], of a kind and size the app can use. */
    fun eligible(entries: List<FolderEntry>, lastScan: Long): List<FolderEntry> = entries
        .filter { it.mimeType != DIRECTORY }
        // Inclusive on purpose: several files can share a time, and a cut in the middle of them must not lose the rest.
        .filter { it.lastModified == 0L || it.lastModified >= lastScan }
        .filter { ScanPolicy.shouldIngest(it.mimeType, it.sizeBytes) }

    /**
     * @param lastScan the cutoff stored by the previous scan (0 for a folder never scanned)
     * @param alreadySaved true when the file with this document id is already in the vault (a safety net: a file whose
     *   date changed but whose content was seen is not copied twice)
     * @param retry document ids whose copy failed earlier: they are taken again however old they are, and do not move
     *   the cutoff, so one bad file neither gets lost nor holds back the files after it
     */
    fun plan(
        entries: List<FolderEntry>,
        lastScan: Long,
        now: Long,
        maxPerRun: Int = MAX_PER_RUN,
        retry: Set<String> = emptySet(),
        alreadySaved: (String) -> Boolean = { false },
    ): ScanBatch {
        val candidates = eligible(entries, lastScan)
            .filterNot { it.documentId in retry || alreadySaved(it.documentId) }
            .sortedBy { it.lastModified }
        val batch = candidates.take(maxPerRun)
        val more = candidates.size > batch.size
        // Everything was taken: look only at newer files next time. Otherwise stop where this batch stopped.
        val cutoff = if (more) batch.last().lastModified else now
        val again = eligible(entries, 0)
            .filter { it.documentId in retry && !alreadySaved(it.documentId) }
            .take(maxPerRun)
        return ScanBatch(batch + again, more, cutoff)
    }
}
