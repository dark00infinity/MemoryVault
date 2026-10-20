package com.memoryvault.app.ml.storage

import android.content.Context
import androidx.room.Room
import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.date.IcuRelativeDates
import com.memoryvault.app.core.data.room.ChunkDateEntity
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChunkDateIndexerTest {

    private lateinit var db: MemoryVaultDatabase
    private lateinit var indexer: ChunkDateIndexer
    private val locales = listOf(Locale.ENGLISH)

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, MemoryVaultDatabase::class.java).allowMainThreadQueries().build()
        indexer = ChunkDateIndexer(DateResolver(IcuRelativeDates(locales), locales), db.chunkDao())
    }

    @After
    fun tearDown() = db.close()

    private fun day(year: Int, month: Int, dayOfMonth: Int): Long =
        Calendar.getInstance().apply { clear(); set(year, month, dayOfMonth) }.timeInMillis

    private suspend fun chunk(id: String, text: String, file: String = "m1"): ChunkEntity =
        ChunkEntity(id, text, file, 0).also { db.chunkDao().insertChunks(listOf(it)) }

    @Test
    fun `the days written in a chunk can be found by a period`() = runTest {
        val c = chunk("c1", "Electricity bill due 28 October 2026. Reading taken 3 October 2026.")
        indexer.index(listOf(c))
        val inLateOctober = db.chunkDao().getChunkIdsWithDateBetween(day(2026, Calendar.OCTOBER, 25), day(2026, Calendar.OCTOBER, 31), 10)
        assertEquals(listOf("c1"), inLateOctober)
        val inNovember = db.chunkDao().getChunkIdsWithDateBetween(day(2026, Calendar.NOVEMBER, 1), day(2026, Calendar.NOVEMBER, 30), 10)
        assertTrue(inNovember.isEmpty())
    }

    @Test
    fun `a chunk with no date is marked as read and is not a date match`() = runTest {
        val c = chunk("c1", "Aman is my friend from college.")
        indexer.index(listOf(c))
        assertTrue(db.chunkDao().getChunksNeedingDates(10).isEmpty())
        assertTrue(db.chunkDao().getChunkIdsWithDateBetween(0, Long.MAX_VALUE, 10).isEmpty())
    }

    @Test
    fun `backfill reads the chunks saved before dates were indexed and only those`() = runTest {
        val old = chunk("old", "Premium due 5 December 2026.")
        val done = chunk("done", "Rent due 1 December 2026.")
        indexer.index(listOf(done))
        assertEquals(listOf("old"), db.chunkDao().getChunksNeedingDates(10).map { it.id })
        indexer.backfill(batch = 1)
        assertTrue(db.chunkDao().getChunksNeedingDates(10).isEmpty())
        assertEquals(listOf("old"), db.chunkDao().getChunkIdsWithDateBetween(day(2026, Calendar.DECEMBER, 4), day(2026, Calendar.DECEMBER, 6), 10))
    }

    @Test
    fun `deleting a chunk removes its dates`() = runTest {
        val c = chunk("c1", "Premium due 5 December 2026.", file = "m1")
        indexer.index(listOf(c))
        db.chunkDao().deleteChunksForFile("m1")
        assertTrue(db.chunkDao().getChunkIdsWithDateBetween(0, Long.MAX_VALUE, 10).isEmpty())
    }

    @Test
    fun `re-saving a chunk replaces its dates`() = runTest {
        val first = chunk("c1", "Due 5 December 2026.")
        indexer.index(listOf(first))
        val again = chunk("c1", "Due 9 January 2027.")
        indexer.index(listOf(again))
        assertTrue(db.chunkDao().getChunkIdsWithDateBetween(day(2026, Calendar.DECEMBER, 1), day(2026, Calendar.DECEMBER, 31), 10).isEmpty())
        assertEquals(listOf("c1"), db.chunkDao().getChunkIdsWithDateBetween(day(2027, Calendar.JANUARY, 1), day(2027, Calendar.JANUARY, 31), 10))
    }

    @Test
    fun `the same day written twice is stored once`() = runTest {
        val c = chunk("c1", "Due 5 December 2026, reminder on 5 December 2026.")
        indexer.index(listOf(c))
        val rows = db.chunkDao().getChunkIdsWithDateBetween(day(2026, Calendar.DECEMBER, 5), day(2026, Calendar.DECEMBER, 5), 10)
        assertEquals(1, rows.size)
    }

    @Test
    fun `no date marker is outside every real period`() {
        assertTrue(ChunkDateEntity.NO_DATE < 0)
    }
}
