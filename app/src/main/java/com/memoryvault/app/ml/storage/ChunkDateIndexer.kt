package com.memoryvault.app.ml.storage

import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.ChunkDateEntity
import com.memoryvault.app.core.data.room.ChunkEntity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Records the calendar days written in each chunk's text, so a question about a period ("which bills are due this week",
 * "what do I have tomorrow") can find the chunks whose own dates fall in it, not only the items saved then. The dates are
 * read by the same locale-based [DateResolver] that reads the question, so no month names or formats are listed here.
 * A year-less date such as "5 Nov" is taken as the occurrence nearest to today.
 */
@Singleton
class ChunkDateIndexer @Inject constructor(
    private val resolver: DateResolver,
    private val chunkDao: ChunkDao,
) {

    /** Reads [chunks] and saves their days; a chunk without a date gets a marker row so it is not read again. */
    suspend fun index(chunks: List<ChunkEntity>, nowMillis: Long = System.currentTimeMillis()) {
        if (chunks.isEmpty()) return
        val rows = ArrayList<ChunkDateEntity>()
        for (chunk in chunks) {
            val days = resolver.findExplicitDates(chunk.text, nowMillis, DateResolver.YearRule.NEAREST).map { it.dayStartMillis }.distinct()
            if (days.isEmpty()) rows.add(ChunkDateEntity(chunk.id, ChunkDateEntity.NO_DATE)) else days.forEach { rows.add(ChunkDateEntity(chunk.id, it)) }
        }
        chunkDao.insertDates(rows)
    }

    /** Reads the chunks saved before dates were indexed, [batch] at a time, until none are left. */
    suspend fun backfill(batch: Int = 200) {
        while (true) {
            val chunks = chunkDao.getChunksNeedingDates(batch)
            if (chunks.isEmpty()) return
            index(chunks)
        }
    }
}
