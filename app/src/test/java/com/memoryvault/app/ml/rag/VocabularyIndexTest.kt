package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.ChunkText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class VocabularyIndexTest {

    /** The chunk table as a list of (row id, text), read through a fake DAO. */
    private val rows = ArrayList<Pair<Long, String>>()
    private var nextRowId = 1L
    private val dao = mockk<ChunkDao>()
    private val index = VocabularyIndex(dao)

    init {
        coEvery { dao.getChunkCount() } answers { rows.size }
        coEvery { dao.maxRowId() } answers { rows.maxOfOrNull { it.first } ?: 0L }
        coEvery { dao.getTexts(any(), any()) } answers {
            val limit = firstArg<Int>()
            val offset = secondArg<Int>()
            rows.sortedBy { it.first }.drop(offset).take(limit).map { it.second }
        }
        coEvery { dao.getTextsAfter(any(), any()) } answers {
            val after = firstArg<Long>()
            val limit = secondArg<Int>()
            rows.filter { it.first > after }.sortedBy { it.first }.take(limit).map { ChunkText(it.first, it.second) }
        }
    }

    private fun add(text: String): Long = nextRowId++.also { rows.add(it to text) }

    private fun remove(rowId: Long) {
        rows.removeAll { it.first == rowId }
    }

    @Test
    fun `the first question reads all the text once`() = runTest {
        add("electricity bill due")
        add("passport renewal")
        val vocab = index.snapshot()
        assertEquals("electricity", vocab.corrector.correction("electrcity"))
        assertEquals(1, index.fullRebuilds)
    }

    @Test
    fun `nothing changed means nothing is read again`() = runTest {
        add("electricity bill due")
        val first = index.snapshot()
        val second = index.snapshot()
        assertSame(first, second)
        assertEquals(1, index.fullRebuilds)
    }

    @Test
    fun `added chunks are merged without reading the old text again`() = runTest {
        add("electricity bill due")
        index.snapshot()
        coVerify(exactly = 1) { dao.getTexts(any(), any()) }

        add("passport renewal appointment")
        val vocab = index.snapshot()
        // The new word is known; the old words are still known.
        assertEquals("passport", vocab.corrector.correction("pasport"))
        assertEquals("electricity", vocab.corrector.correction("electrcity"))
        assertEquals(1, index.fullRebuilds)
        // Only the first build paged through the whole table.
        coVerify(exactly = 1) { dao.getTexts(any(), any()) }
    }

    @Test
    fun `an earlier snapshot is not changed by a later merge`() = runTest {
        add("electricity bill due")
        val before = index.snapshot()
        add("passport renewal appointment")
        index.snapshot()
        assertNull(before.corrector.correction("pasport"))
    }

    @Test
    fun `a chunk replaced by another with the same count rebuilds the list`() = runTest {
        val old = add("electricity bill due")
        add("passport renewal")
        index.snapshot()

        // An item is re-processed: its chunk is deleted and a new one with other words is added. The count is unchanged.
        remove(old)
        add("insurance premium reminder")
        val vocab = index.snapshot()

        assertEquals(2, index.fullRebuilds)
        assertEquals("insurance", vocab.corrector.correction("insurence"))
        // The removed text no longer counts as saved, so its word is not a candidate any more.
        assertNull(vocab.corrector.correction("electrcity"))
    }

    @Test
    fun `fewer chunks rebuild the list`() = runTest {
        val first = add("electricity bill due")
        add("passport renewal")
        index.snapshot()
        remove(first)
        val vocab = index.snapshot()
        assertEquals(2, index.fullRebuilds)
        assertNotNull(vocab)
        assertNull(vocab.corrector.correction("electrcity"))
    }

    @Test
    fun `chunks added and another removed fall back to a full rebuild`() = runTest {
        val first = add("electricity bill due")
        index.snapshot()
        remove(first)
        add("passport renewal")
        add("insurance premium")
        val vocab = index.snapshot()
        assertEquals(2, index.fullRebuilds)
        assertEquals("passport", vocab.corrector.correction("pasport"))
        assertNull(vocab.corrector.correction("electrcity"))
    }
}
