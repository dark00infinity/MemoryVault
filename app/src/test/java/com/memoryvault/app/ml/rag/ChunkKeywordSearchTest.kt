package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.FtsQuery
import com.memoryvault.app.core.data.room.MemoryDao
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkKeywordSearchTest {

    private val dao = mockk<ChunkDao>()
    private val memories = mockk<MemoryDao>(relaxed = true)
    private val search = ChunkKeywordSearch(dao, memories)

    private fun chunk(id: String) = ChunkEntity(id, "text $id", "f", 0, null)

    private fun stub(total: Int, vararg words: Pair<String, List<ChunkEntity>>) {
        coEvery { dao.getChunkCount() } returns total
        for ((word, hits) in words) {
            coEvery { dao.countMatching(FtsQuery.term(word)!!) } returns hits.size
            coEvery { dao.findMatching(FtsQuery.term(word)!!, any()) } returns hits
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
        assertTrue("rare" in ids)
        // sharing only the common word is not a keyword match at all
        assertTrue("common" !in ids)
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
    fun `user typed operators and wildcards cannot act as query syntax`() = runTest {
        coEvery { dao.getChunkCount() } returns 10
        coEvery { dao.countMatching(any()) } returns 0
        search.search(listOf("50%_off", "\"quoted\" OR*", "%%%"))
        // Each word is one quoted phrase, so nothing typed can act as full-text syntax; punctuation alone is not searched.
        coVerify { dao.countMatching("\"50%_off*\"") }
        coVerify { dao.countMatching("\"quoted OR*\"") }
        coVerify(exactly = 2) { dao.countMatching(any()) }
    }

    @Test
    fun `a chunk that only shares a weak word is dropped`() = runTest {
        val strong = chunk("strong")
        val weak = chunk("weak")
        stub(
            100,
            "insurance" to listOf(strong),
            "my" to listOf(strong, weak, chunk("x1"), chunk("x2"), chunk("x3"), chunk("x4"), chunk("x5"), chunk("x6")),
        )
        assertEquals(listOf("strong"), search.search(listOf("my", "insurance")).chunks.map { it.id })
    }


    @Test
    fun `the name the user gave an item finds its chunks`() = runTest {
        coEvery { dao.getChunkCount() } returns 20
        coEvery { dao.countMatching(any()) } returns 0 // the word appears in no text at all
        coEvery { memories.countMemories() } returns 10
        coEvery { memories.searchLabels(FtsQuery.term("doctor")!!) } returns listOf("doctor_appointment")
        coEvery { dao.getChunksForFile("doctor_appointment") } returns listOf(chunk("appt1"))
        val result = search.search(listOf("which", "doctor"))
        assertEquals(listOf("appt1"), result.chunks.map { it.id })
    }

    @Test
    fun `a word that is in many names counts for less`() = runTest {
        coEvery { dao.getChunkCount() } returns 50
        coEvery { dao.countMatching(any()) } returns 0
        coEvery { memories.countMemories() } returns 10
        coEvery { memories.searchLabels(FtsQuery.term("bill")!!) } returns listOf("a", "b", "c")
        coEvery { memories.searchLabels(FtsQuery.term("passport")!!) } returns listOf("p")
        coEvery { dao.getChunksForFile("a") } returns listOf(chunk("ca"))
        coEvery { dao.getChunksForFile("b") } returns listOf(chunk("cb"))
        coEvery { dao.getChunksForFile("c") } returns listOf(chunk("cc"))
        coEvery { dao.getChunksForFile("p") } returns listOf(chunk("cp"))
        val ids = search.search(listOf("bill", "passport")).chunks.map { it.id }
        assertEquals("cp", ids.first())
    }

    @Test
    fun `a rare word is strong evidence`() = runTest {
        stub(100, "insurance" to listOf(chunk("a")))
        assertTrue(search.search(listOf("insurance")).strong)
    }

    @Test
    fun `only common words are not strong evidence`() = runTest {
        stub(100, "my" to (1..30).map { chunk("m$it") })
        assertTrue(!search.search(listOf("my")).strong)
    }

    @Test
    fun `no match is not strong evidence`() = runTest {
        stub(100, "ghost" to emptyList())
        assertTrue(!search.search(listOf("ghost")).strong)
    }

    @Test
    fun `no items means no label search`() = runTest {
        coEvery { dao.getChunkCount() } returns 5
        coEvery { dao.countMatching(any()) } returns 0
        coEvery { memories.countMemories() } returns 0
        assertTrue(search.search(listOf("doctor")).chunks.isEmpty())
        coVerify(exactly = 0) { memories.searchLabels(any()) }
    }
}
