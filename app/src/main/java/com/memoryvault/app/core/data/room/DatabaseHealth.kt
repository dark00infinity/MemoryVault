package com.memoryvault.app.core.data.room

/**
 * What a check of the saved items finds. Used after the chaos drills (a process killed in the middle of work, memory taken
 * away, the network cut) to show that nothing was lost or left half done; also available to a debug build.
 */
data class DatabaseHealthReport(
    /** Problems found by SQLCipher's integrity check (0 when the file is sound). */
    val integrityProblems: Int,
    /** Chunks whose item no longer exists: text that nobody can open and that search might still find. */
    val orphanChunks: Int,
    /** Items still marked as being processed (normal while work runs; after a quiet period they should be 0). */
    val itemsStillProcessing: Int,
    /** Chunks with no search vector from the model in use (due for the background re-index). */
    val chunksWithoutVector: Int,
    val items: Int,
    val chunks: Int,
) {
    val sound: Boolean get() = integrityProblems == 0 && orphanChunks == 0

    override fun toString() =
        "items=$items chunks=$chunks integrityProblems=$integrityProblems orphanChunks=$orphanChunks " +
            "stillProcessing=$itemsStillProcessing withoutVector=$chunksWithoutVector"
}

object DatabaseHealth {

    fun check(db: MemoryVaultDatabase, currentEmbeddingModel: String): DatabaseHealthReport {
        val sql = db.openHelper.readableDatabase
        fun count(query: String, vararg args: Any): Int = sql.query(query, args).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        // One row per problem, none when sound.
        val integrity = sql.query("PRAGMA cipher_integrity_check").use { it.count }
        return DatabaseHealthReport(
            integrityProblems = integrity,
            orphanChunks = count("SELECT COUNT(*) FROM chunks WHERE fileId NOT IN (SELECT id FROM memories)"),
            itemsStillProcessing = count("SELECT COUNT(*) FROM memories WHERE status = 'PROCESSING'"),
            chunksWithoutVector = count("SELECT COUNT(*) FROM chunks WHERE embeddingBlob IS NULL OR embeddingModel != ?", currentEmbeddingModel),
            items = count("SELECT COUNT(*) FROM memories"),
            chunks = count("SELECT COUNT(*) FROM chunks"),
        )
    }
}
