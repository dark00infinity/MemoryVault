package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.LikePattern
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkKeywordSearchTest {

    private val dao = mockk<ChunkDao>()
    private val search = ChunkKeywordSearch(dao)

    private fun chunk(id: String) = ChunkEntity(id, "text $id", "f", 0, null)

    private fun stub(total: Int, vararg words: Pair<String, List<ChunkEntity>>) {
        coEvery { dao.getChunkCount() } returns total
        for ((word, hits) in words) {
            coEvery { dao.countMatching(LikePattern.contains(word)) } returns hits.size
            coEvery { dao.findMatching(LikePattern.contains(word), any()) } returns hits
        }
    }

    @Test
    fun `an empty store or no words finds nothing without querying text`() = runTest {
        coEvery { dao.getChunkCount() } returns 0
        assertTrue(search.search(listOf("insurance")).chunks.isEmpty())
        coEvery { dao.getChunkCount() } returns 10
        assertTrue(search.search(emptyList()).chunks.isEmpty())
    }

    @Test
    fun `words found nowhere are never fetched`() = runTest {
        stub(10, "ghost" to emptyList())
        val result = search.search(listOf("ghost"))
        assertTrue(result.chunks.isEmpty())
        coVerify(exactly = 0) { dao.findMatching(any(), any()) }
    }

    @Test
    fun `chunks matching more or rarer words rank higher`() = runTest {
        val both = chunk("both")
        val rareOnly = chunk("rare")
        val commonOnly = chunk("common")
        stub(
            100,
            "passport" to listOf(both, rareOnly),
            "note" to listOf(both, commonOnly, chunk("x1"), chunk("x2"), chunk("x3"), chunk("x4")),
        )
        val ids = search.search(listOf("passport", "note")).chunks.map { it.id }
        assertEquals("both", ids.first())
        assertTrue(ids.indexOf("rare") < ids.indexOf("common"))
    }

    @Test
    fun `filler words in most chunks are ignored once there is enough data`() = runTest {
        val hits = (1..80).map { chunk("c$it") }
        stub(100, "the" to hits, "bill" to listOf(chunk("bill1")))
        val result = search.search(listOf("the", "bill"))
        assertEquals(listOf("bill"), result.keywords.map { it.word })
        assertEquals(listOf("bill1"), result.chunks.map { it.id })
    }

    @Test
    fun `duplicate words are searched once and the word count is capped`() = runTest {
        val words = (1..40).map { "w$it" }
        coEvery { dao.getChunkCount() } returns 100
        coEvery { dao.countMatching(any()) } returns 0
        search.search(words + words)
        coVerify(exactly = 16) { dao.countMatching(any()) }
    }

    @Test
    fun `user typed wildcards are escaped`() = runTest {
        coEvery { dao.getChunkCount() } returns 10
        coEvery { dao.countMatching(any()) } returns 0
        search.search(listOf("50%_off"))
        coVerify { dao.countMatching("%50\\%\\_off%") }
    }
}

class LikePatternTest {

    @Test
    fun `plain text is wrapped`() {
        assertEquals("%hotel%", LikePattern.contains("hotel"))
    }

    @Test
    fun `wildcards and the escape character are escaped`() {
        assertEquals("%50\\% off%", LikePattern.contains("50% off"))
        assertEquals("%a\\_b%", LikePattern.contains("a_b"))
        assertEquals("%back\\\\slash%", LikePattern.contains("back\\slash"))
    }

    @Test
    fun `empty text matches everything`() {
        assertEquals("%%", LikePattern.contains(""))
    }

    @Test
    fun `quotes are left for the database layer to bind`() {
        assertEquals("%it's%", LikePattern.contains("it's"))
    }
}
