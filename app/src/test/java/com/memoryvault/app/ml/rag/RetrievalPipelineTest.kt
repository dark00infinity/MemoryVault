package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the RRF (Reciprocal Rank Fusion) algorithm used in the retrieval pipeline.
 * Since RetrievalPipeline depends on Android/Room/ObjectBox, we test the core
 * ranking algorithm in isolation.
 */
class RetrievalPipelineTest {

    /**
     * Replicates the RRF fusion algorithm from RetrievalPipeline.
     */
    private fun rrfFuse(
        dense: List<Pair<String, Int>>,
        keyword: List<Pair<String, Int>>,
        k: Int = 60,
    ): List<Pair<String, Double>> {
        val scores = HashMap<String, Double>()
        dense.forEachIndexed { idx, (chunkId, _) ->
            scores.merge(chunkId, 1.0 / (k + idx + 1)) { a, b -> a + b }
        }
        keyword.forEachIndexed { idx, (chunkId, _) ->
            scores.merge(chunkId, 1.0 / (k + idx + 1)) { a, b -> a + b }
        }
        return scores.entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
    }

    @Test
    fun `RRF fuses dense and keyword results correctly`() {
        val dense = listOf("chunk1" to 0, "chunk2" to 1, "chunk3" to 2)
        val keyword = listOf("chunk2" to 0, "chunk4" to 1, "chunk1" to 2)

        val fused = rrfFuse(dense, keyword)

        // chunk1 appears in both lists (rank 0 in dense, rank 2 in keyword)
        // chunk2 appears in both lists (rank 1 in dense, rank 0 in keyword)
        // chunk3 only in dense (rank 2)
        // chunk4 only in keyword (rank 1)

        val chunk1Score = fused.first { it.first == "chunk1" }.second
        val chunk2Score = fused.first { it.first == "chunk2" }.second
        val chunk3Score = fused.first { it.first == "chunk3" }.second
        val chunk4Score = fused.first { it.first == "chunk4" }.second

        // Chunks appearing in both lists should have higher scores
        assertTrue("chunk1 (in both) should score higher than chunk3 (dense only)", chunk1Score > chunk3Score)
        assertTrue("chunk2 (in both) should score higher than chunk4 (keyword only)", chunk2Score > chunk4Score)
    }

    @Test
    fun `RRF returns all unique chunk IDs`() {
        val dense = listOf("a" to 0, "b" to 1)
        val keyword = listOf("c" to 0, "d" to 1)

        val fused = rrfFuse(dense, keyword)

        assertEquals(4, fused.size)
        val ids = fused.map { it.first }.toSet()
        assertTrue(ids.contains("a"))
        assertTrue(ids.contains("b"))
        assertTrue(ids.contains("c"))
        assertTrue(ids.contains("d"))
    }

    @Test
    fun `RRF handles empty lists`() {
        val fused = rrfFuse(emptyList(), emptyList())
        assertTrue(fused.isEmpty())
    }

    @Test
    fun `RRF handles one empty list`() {
        val dense = listOf("a" to 0, "b" to 1)
        val fused = rrfFuse(dense, emptyList())

        assertEquals(2, fused.size)
        assertEquals("a", fused.first().first)
    }

    @Test
    fun `RRF ranks items appearing in both lists higher`() {
        val dense = listOf("shared" to 0, "only_dense" to 1)
        val keyword = listOf("only_keyword" to 0, "shared" to 1)

        val fused = rrfFuse(dense, keyword)
        val topItem = fused.first()

        assertEquals("shared", topItem.first)
    }

    @Test
    fun `RRF scores are positive`() {
        val dense = listOf("a" to 0, "b" to 1)
        val keyword = listOf("b" to 0, "c" to 1)

        val fused = rrfFuse(dense, keyword)
        fused.forEach { (_, score) ->
            assertTrue("Score should be positive", score > 0)
        }
    }
}
