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
    /** Problems found by SQLite's own check of pages and indexes (0 when sound). SQLCipher's check above covers the encryption only. */
    val pageProblems: Int = 0,
    /** Full-text indexes that do not match their tables (keyword search would miss or invent results). */
    val searchIndexProblems: Int = 0,
    /** Places where one item has two chunks at the same position: the same text saved twice. */
    val duplicateChunks: Int = 0,
) {
    /** The file itself is damaged, as opposed to work that the background jobs still have to finish. */
    val damaged: Boolean get() = integrityProblems > 0 || pageProblems > 0 || searchIndexProblems > 0

    val sound: Boolean get() = !damaged && orphanChunks == 0 && duplicateChunks == 0

    override fun toString() =
        "items=$items chunks=$chunks integrityProblems=$integrityProblems orphanChunks=$orphanChunks " +
            "stillProcessing=$itemsStillProcessing withoutVector=$chunksWithoutVector pageProblems=$pageProblems " +
            "searchIndexProblems=$searchIndexProblems duplicateChunks=$duplicateChunks"
}

object DatabaseHealth {

    fun check(db: MemoryVaultDatabase, currentEmbeddingModel: String): DatabaseHealthReport {
        val sql = db.openHelper.readableDatabase
        fun count(query: String, vararg args: Any): Int = sql.query(query, args).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        // One row per problem, none when sound.
        val integrity = sql.query("PRAGMA cipher_integrity_check").use { it.count }
        // One row saying "ok" when sound, otherwise one row per problem.
        val pages = sql.query("PRAGMA integrity_check").use { rows ->
            generateSequence { if (rows.moveToNext()) rows.getString(0) else null }.count { it != "ok" }
        }
        val searchIndexes = listOf("chunks_fts", "memories_fts").count { table ->
            // The check only reads, but SQLite takes it as a write. It fails when the index and its table differ.
            runCatching { db.openHelper.writableDatabase.execSQL("INSERT INTO `$table`(`$table`) VALUES ('integrity-check')") }.isFailure
        }
        return DatabaseHealthReport(
            integrityProblems = integrity,
            orphanChunks = count("SELECT COUNT(*) FROM chunks WHERE fileId NOT IN (SELECT id FROM memories)"),
            itemsStillProcessing = count("SELECT COUNT(*) FROM memories WHERE status = 'PROCESSING'"),
            chunksWithoutVector = count("SELECT COUNT(*) FROM chunks WHERE embeddingBlob IS NULL OR embeddingModel != ?", currentEmbeddingModel),
            items = count("SELECT COUNT(*) FROM memories"),
            chunks = count("SELECT COUNT(*) FROM chunks"),
            pageProblems = pages,
            searchIndexProblems = searchIndexes,
            duplicateChunks = count("SELECT COUNT(*) FROM (SELECT 1 FROM chunks GROUP BY fileId, chunkIndex HAVING COUNT(*) > 1)"),
        )
    }
}
