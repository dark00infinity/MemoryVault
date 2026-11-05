package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RankFusionTest {

    @Test
    fun `an id in both lists beats ids in one list`() {
        val fused = RankFusion.fuse(listOf(listOf("a", "b"), listOf("c", "a")))
        assertEquals("a", fused.first().first)
    }

    @Test
    fun `scores follow the reciprocal rank formula`() {
        val fused = RankFusion.fuse(listOf(listOf("a"), listOf("a")))
        assertEquals(2.0 / (RankFusion.RRF_K + 1), fused.single().second, 1e-12)
    }

    @Test
    fun `every distinct id appears exactly once`() {
        val fused = RankFusion.fuse(listOf(listOf("a", "b", "c"), listOf("c", "d")))
        assertEquals(listOf("a", "b", "c", "d").toSet(), fused.map { it.first }.toSet())
        assertEquals(4, fused.size)
    }

    @Test
    fun `empty input gives empty output`() {
        assertTrue(RankFusion.fuse(emptyList()).isEmpty())
        assertTrue(RankFusion.fuse(listOf(emptyList(), emptyList())).isEmpty())
    }

    @Test
    fun `one empty list leaves the other order intact`() {
        val fused = RankFusion.fuse(listOf(listOf("x", "y", "z"), emptyList()))
        assertEquals(listOf("x", "y", "z"), fused.map { it.first })
    }

    @Test
    fun `a repeated id inside one list is counted once at its best rank`() {
        val fused = RankFusion.fuse(listOf(listOf("a", "a", "a"), listOf("b")))
        val a = fused.first { it.first == "a" }.second
        val b = fused.first { it.first == "b" }.second
        assertEquals(1.0 / (RankFusion.RRF_K + 1), a, 1e-12)
        assertEquals(a, b, 1e-12)
    }

    @Test
    fun `ties keep first seen order`() {
        val fused = RankFusion.fuse(listOf(listOf("first"), listOf("second")))
        assertEquals(listOf("first", "second"), fused.map { it.first })
    }

    @Test
    fun `result is deterministic`() {
        val input = listOf(listOf("a", "b", "c", "d"), listOf("d", "c", "b", "a"))
        assertEquals(RankFusion.fuse(input), RankFusion.fuse(input))
    }

    @Test
    fun `boost can lift a lower ranked id above a higher one`() {
        val plain = RankFusion.fuse(listOf(listOf("top", "low")))
        assertEquals("top", plain.first().first)
        val boosted = RankFusion.fuse(listOf(listOf("top", "low")), boostedIds = setOf("low"), boost = 0.5)
        assertEquals("low", boosted.first().first)
    }

    @Test
    fun `boosting an id that is not ranked adds nothing`() {
        val fused = RankFusion.fuse(listOf(listOf("a")), boostedIds = setOf("ghost"))
        assertEquals(listOf("a"), fused.map { it.first })
    }

    @Test
    fun `scores are all positive and sorted descending`() {
        val fused = RankFusion.fuse(listOf((1..50).map { "d$it" }, (1..50).map { "k$it" }))
        assertTrue(fused.all { it.second > 0 })
        assertEquals(fused.sortedByDescending { it.second }, fused)
    }

    @Test
    fun `large rankings are fused quickly`() {
        val big = (1..50_000).map { "id$it" }
        val start = System.nanoTime()
        val fused = RankFusion.fuse(listOf(big, big.reversed()))
        assertEquals(50_000, fused.size)
        assertTrue("took too long", (System.nanoTime() - start) / 1_000_000 < 3_000)
    }
}

class ContextSelectorTest {

    private fun chunk(id: String, text: String, file: String = "f1") =
        Chunk(id = id, text = text, fileId = file, chunkIndex = 0)

    private fun candidates(vararg chunks: Chunk) = chunks.associateBy { it.id }

    @Test
    fun `keeps ranked order`() {
        val c = candidates(chunk("a", "one"), chunk("b", "two"), chunk("c", "three"))
        val chosen = ContextSelector.select(listOf("c", "a", "b"), c, maxChunks = 5, charBudget = 1000)
        assertEquals(listOf("c", "a", "b"), chosen.map { it.id })
    }

    @Test
    fun `stops at the chunk limit`() {
        val c = candidates(*(1..10).map { chunk("c$it", "text $it") }.toTypedArray())
        val chosen = ContextSelector.select((1..10).map { "c$it" }, c, maxChunks = 3, charBudget = 1000)
        assertEquals(3, chosen.size)
    }

    @Test
    fun `duplicate text is dropped even with different ids`() {
        val c = candidates(chunk("a", "same text"), chunk("b", "same text"), chunk("c", "other"))
        val chosen = ContextSelector.select(listOf("a", "b", "c"), c, maxChunks = 5, charBudget = 1000)
        assertEquals(listOf("a", "c"), chosen.map { it.id })
    }

    @Test
    fun `duplicate detection ignores surrounding whitespace`() {
        val c = candidates(chunk("a", "text"), chunk("b", "  text \n"))
        assertEquals(1, ContextSelector.select(listOf("a", "b"), c, 5, 1000).size)
    }

    @Test
    fun `chunks that do not fit the budget are skipped but smaller later ones are kept`() {
        val c = candidates(chunk("a", "x".repeat(60)), chunk("b", "y".repeat(60)), chunk("c", "z".repeat(10)))
        val chosen = ContextSelector.select(listOf("a", "b", "c"), c, maxChunks = 5, charBudget = 80)
        assertEquals(listOf("a", "c"), chosen.map { it.id })
    }

    @Test
    fun `the first chunk is kept even when it alone exceeds the budget`() {
        val c = candidates(chunk("a", "x".repeat(500)))
        val chosen = ContextSelector.select(listOf("a"), c, maxChunks = 5, charBudget = 100)
        assertEquals(listOf("a"), chosen.map { it.id })
    }

    @Test
    fun `ids without a candidate are skipped`() {
        val c = candidates(chunk("b", "present"))
        val chosen = ContextSelector.select(listOf("ghost", "b"), c, maxChunks = 5, charBudget = 1000)
        assertEquals(listOf("b"), chosen.map { it.id })
    }

    @Test
    fun `per file cap spreads the context across files`() {
        val c = candidates(
            chunk("a1", "a one", "A"), chunk("a2", "a two", "A"), chunk("a3", "a three", "A"),
            chunk("b1", "b one", "B"),
        )
        val chosen = ContextSelector.select(listOf("a1", "a2", "a3", "b1"), c, 5, 1000, perFileCap = 2)
        assertEquals(listOf("a1", "a2", "b1"), chosen.map { it.id })
    }

    @Test
    fun `empty input gives empty output`() {
        assertTrue(ContextSelector.select(emptyList(), emptyMap(), 5, 1000).isEmpty())
        assertTrue(ContextSelector.select(listOf("a"), emptyMap(), 5, 1000).isEmpty())
    }

    @Test
    fun `zero chunk limit selects nothing`() {
        val c = candidates(chunk("a", "text"))
        assertTrue(ContextSelector.select(listOf("a"), c, maxChunks = 0, charBudget = 1000).isEmpty())
    }

    @Test
    fun `the budget can be counted in another unit`() {
        // Two chunks of 10 characters, but one is all digits: by an estimate that counts every digit, it does not fit.
        val c = candidates(chunk("a", "abcdefghij"), chunk("b", "1234567890"), chunk("c", "klmnopqrst"))
        val chosen = ContextSelector.select(listOf("a", "b", "c"), c, maxChunks = 5, charBudget = 8, cost = { PointerReply.estimatedTokens(it.text) })
        assertEquals(listOf("a", "c"), chosen.map { it.id })
    }
}
