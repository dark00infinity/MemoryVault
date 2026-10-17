package com.memoryvault.app.ml.vector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.sqrt

class FlatVectorIndexTest {

    private val dims = 64

    private fun unit(seed: Long, size: Int = dims): FloatArray {
        val r = Random(seed)
        val v = FloatArray(size) { r.nextGaussian().toFloat() }
        val n = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
        return FloatArray(size) { v[it] / n }
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return (dot / sqrt(na * nb)).toFloat()
    }

    /** The comparison the index replaces: subtract the average, scale to length one, take the cosine. */
    private fun centredCosine(a: FloatArray, b: FloatArray, centre: FloatArray): Float =
        cosine(FloatArray(a.size) { a[it] - centre[it] }, FloatArray(b.size) { b[it] - centre[it] })

    private fun average(vectors: List<FloatArray>): FloatArray =
        FloatArray(dims) { j -> vectors.sumOf { it[j].toDouble() }.toFloat() / vectors.size }

    @Test
    fun `the stored vector is its own best match`() {
        val index = FlatVectorIndex(dims)
        (1..5).forEach { index.add("c$it", "f$it", unit(it.toLong())) }
        val hit = index.search(unit(3), 1).single()
        assertEquals("c3", hit.chunkId)
        assertEquals(1f, hit.score, 0.02f)
    }

    @Test
    fun `without an average the score is the cosine, within quantisation error`() {
        val vectors = (1..6).map { unit(it.toLong()) }
        val index = FlatVectorIndex(dims)
        vectors.forEachIndexed { i, v -> index.add("c$i", "f", v) }
        val query = unit(100)
        for (hit in index.search(query, 6)) {
            val expected = cosine(vectors[hit.chunkId.substring(1).toInt()], query)
            assertEquals(expected, hit.score, 0.02f)
        }
    }

    @Test
    fun `with enough vectors the score equals comparing after subtracting the average`() {
        val shared = FloatArray(dims) { 1f }
        val vectors = (1..40).map { i -> unit(i.toLong()).let { v -> FloatArray(dims) { shared[it] * 0.8f + v[it] } } }
        val index = FlatVectorIndex(dims)
        vectors.forEachIndexed { i, v -> index.add("c$i", "f", v) }
        index.recomputeCentre() // as after loading: the average of all 40, not of the 32 seen at the last doubling
        val query = FloatArray(dims) { shared[it] * 0.8f + unit(500)[it] }
        val centre = average(vectors)
        for (hit in index.search(query, 40)) {
            val expected = centredCosine(vectors[hit.chunkId.substring(1).toInt()], query, centre)
            assertEquals("chunk ${hit.chunkId}", expected, hit.score, 0.03f)
        }
    }

    @Test
    fun `results are best first and limited to topK`() {
        val index = FlatVectorIndex(dims)
        (1..100).forEach { index.add("c$it", "f", unit(it.toLong() + 50)) }
        val hits = index.search(unit(3), 7)
        assertEquals(7, hits.size)
        assertEquals(hits.sortedByDescending { it.score }.map { it.chunkId }, hits.map { it.chunkId })
    }

    @Test
    fun `fewer vectors than topK returns them all`() {
        val index = FlatVectorIndex(dims)
        index.add("a", "f", unit(1))
        index.add("b", "f", unit(2))
        assertEquals(2, index.search(unit(1), 10).size)
    }

    @Test
    fun `adding the same chunk again replaces it`() {
        val index = FlatVectorIndex(dims)
        index.add("dup", "f", unit(1))
        index.add("dup", "f", unit(2))
        assertEquals(1, index.size)
        assertEquals("dup", index.search(unit(2), 1).single().chunkId)
        assertTrue(index.search(unit(2), 1).single().score > 0.95f)
    }

    @Test
    fun `removing a file removes all its vectors and keeps the others intact`() {
        val index = FlatVectorIndex(dims)
        (1..6).forEach { index.add("c$it", if (it % 2 == 0) "even" else "odd", unit(it.toLong())) }
        index.removeFile("even")
        assertEquals(3, index.size)
        for (i in listOf(1, 3, 5)) assertEquals("c$i", index.search(unit(i.toLong()), 1).single().chunkId)
        assertTrue(index.search(unit(2), 3).none { it.chunkId == "c2" })
    }

    @Test
    fun `after most items are removed the average is taken again from what is left`() {
        val shared = FloatArray(dims) { 1f }
        val all = (1..40).map { i -> unit(i.toLong()).let { v -> FloatArray(dims) { shared[it] * 0.8f + v[it] } } }
        val index = FlatVectorIndex(dims)
        all.forEachIndexed { i, v -> index.add("c$i", if (i < 28) "gone" else "kept", v) }
        index.recomputeCentre()
        index.removeFile("gone")
        val kept = all.drop(28)
        val query = FloatArray(dims) { shared[it] * 0.8f + unit(500)[it] }
        val centre = average(kept)
        for (hit in index.search(query, 12)) {
            val expected = centredCosine(all[hit.chunkId.substring(1).toInt()], query, centre)
            assertEquals("chunk ${hit.chunkId}", expected, hit.score, 0.03f)
        }
    }

    @Test
    fun `when too few items are left the old average is dropped and plain cosine is used`() {
        val shared = FloatArray(dims) { 1f }
        val all = (1..30).map { i -> unit(i.toLong()).let { v -> FloatArray(dims) { shared[it] * 0.8f + v[it] } } }
        val index = FlatVectorIndex(dims)
        all.forEachIndexed { i, v -> index.add("c$i", if (i < 25) "gone" else "kept", v) }
        index.recomputeCentre()
        index.removeFile("gone")
        val query = unit(900)
        for (hit in index.search(query, 5)) {
            assertEquals("chunk ${hit.chunkId}", cosine(all[hit.chunkId.substring(1).toInt()], query), hit.score, 0.02f)
        }
    }

    @Test
    fun `removing everything leaves a usable empty index`() {
        val index = FlatVectorIndex(dims)
        index.add("a", "f", unit(1))
        index.removeFile("f")
        assertEquals(0, index.size)
        assertTrue(index.search(unit(1), 5).isEmpty())
        index.add("b", "g", unit(2))
        assertEquals("b", index.search(unit(2), 1).single().chunkId)
    }

    @Test
    fun `removing a missing file does nothing`() {
        val index = FlatVectorIndex(dims)
        index.add("a", "f", unit(1))
        index.removeFile("nope")
        assertEquals(1, index.size)
    }

    @Test
    fun `vectors of another length are ignored and a query of another length finds nothing`() {
        val index = FlatVectorIndex(dims)
        index.add("a", "f", unit(1))
        index.add("wrong", "f", unit(2, size = dims + 1))
        assertEquals(1, index.size)
        assertTrue(index.search(unit(1, size = dims + 1), 3).isEmpty())
    }

    @Test
    fun `capacity grows past its starting size without losing vectors`() {
        val index = FlatVectorIndex(dims, initialCapacity = 2)
        (1..500).forEach { index.add("c$it", "f$it", unit(it.toLong())) }
        assertEquals(500, index.size)
        assertEquals("c321", index.search(unit(321), 1).single().chunkId)
    }

    @Test
    fun `an all zero vector or query does not produce NaN`() {
        val index = FlatVectorIndex(dims)
        index.add("zero", "f", FloatArray(dims))
        (1..10).forEach { index.add("c$it", "f", unit(it.toLong())) }
        assertTrue(index.search(FloatArray(dims), 5).all { !it.score.isNaN() })
        assertTrue(index.search(unit(4), 11).all { !it.score.isNaN() })
    }

    @Test
    fun `identical vectors still search`() {
        val same = FloatArray(dims) { 0.1f }
        val index = FlatVectorIndex(dims)
        (1..12).forEach { index.add("c$it", "f", same) }
        assertEquals(12, index.search(same, 20).size)
    }

    @Test
    fun `quantisation keeps the ranking of well separated neighbours`() {
        val query = unit(999)
        val index = FlatVectorIndex(dims)
        val noise = Random(5)
        (1..2000).forEach { index.add("n$it", "f", unit(it.toLong() + 10_000)) }
        (1..20).forEach { i ->
            index.add("p$i", "f", FloatArray(dims) { query[it] + noise.nextGaussian().toFloat() * 0.03f })
        }
        val found = index.search(query, 20).count { it.chunkId.startsWith("p") }
        assertTrue("only $found of 20 planted vectors found", found >= 19)
    }

    @Test
    fun `a search over fifty thousand vectors completes quickly`() {
        val index = FlatVectorIndex(768, initialCapacity = 50_000)
        val r = Random(1)
        repeat(50_000) { i -> index.add("c$i", "f", FloatArray(768) { r.nextGaussian().toFloat() }) }
        val query = FloatArray(768) { r.nextGaussian().toFloat() }
        index.search(query, 20) // warm up
        val start = System.nanoTime()
        index.search(query, 20)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $ms ms on this computer", ms < 3_000)
    }
}
