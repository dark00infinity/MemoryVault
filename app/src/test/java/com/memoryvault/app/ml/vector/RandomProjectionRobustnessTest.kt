package com.memoryvault.app.ml.vector

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class RandomProjectionRobustnessTest {

    private val projection = RandomProjection()

    private fun unit(seed: Long, dims: Int = 100): FloatArray {
        val r = Random(seed)
        val v = FloatArray(dims) { r.nextGaussian().toFloat() }
        val n = Math.sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
        return FloatArray(dims) { v[it] / n }
    }

    @Test
    fun `two instances produce identical codes`() {
        val v = unit(1)
        assertArrayEquals(RandomProjection().project(v), RandomProjection().project(v))
    }

    @Test
    fun `a vector is at distance zero from itself`() {
        val code = projection.project(unit(2))
        assertEquals(0, projection.hammingDistance(code, code))
    }

    @Test
    fun `the code always has 2048 bits`() {
        assertEquals(32, projection.project(unit(3)).size)
        assertEquals(32, projection.project(FloatArray(100)).size)
    }

    @Test
    fun `near duplicates are far closer than unrelated vectors`() {
        val base = unit(4)
        val r = Random(5)
        val near = FloatArray(100) { base[it] + r.nextGaussian().toFloat() * 0.02f }
        val far = unit(6)
        val code = projection.project(base)
        assertTrue(projection.hammingDistance(code, projection.project(near)) < projection.hammingDistance(code, projection.project(far)) / 4)
    }

    @Test
    fun `unrelated vectors are about half the bits apart`() {
        val d = projection.hammingDistance(projection.project(unit(7)), projection.project(unit(8)))
        assertTrue("distance $d", d in 800..1250)
    }

    @Test
    fun `opposite vectors are nearly all bits apart`() {
        val v = unit(9)
        val d = projection.hammingDistance(projection.project(v), projection.project(FloatArray(100) { -v[it] }))
        assertTrue("distance $d", d > 2000)
    }

    @Test
    fun `scaling a vector does not change its code`() {
        val v = unit(10)
        assertArrayEquals(projection.project(v), projection.project(FloatArray(100) { v[it] * 37f }))
    }

    @Test
    fun `switching dimensions and back still gives consistent codes`() {
        val a = unit(11, 100)
        val first = projection.project(a)
        projection.project(unit(12, 384))
        assertArrayEquals(first, projection.project(a))
    }

    @Test
    fun `the zero vector gives a code without crashing`() {
        val code = projection.project(FloatArray(100))
        assertEquals(32, code.size)
    }

    @Test
    fun `a single dimension vector works`() {
        assertEquals(32, projection.project(floatArrayOf(1f)).size)
    }

    @Test
    fun `extreme values do not break the code`() {
        val code = projection.project(FloatArray(100) { if (it % 2 == 0) 1e30f else -1e30f })
        assertEquals(32, code.size)
    }

    @Test
    fun `hamming distance is symmetric and bounded`() {
        val a = projection.project(unit(13))
        val b = projection.project(unit(14))
        assertEquals(projection.hammingDistance(a, b), projection.hammingDistance(b, a))
        assertTrue(projection.hammingDistance(a, b) in 0..2048)
    }

    @Test
    fun `concurrent projections agree`() {
        val v = unit(15)
        val expected = RandomProjection().project(v)
        val shared = RandomProjection()
        val results = java.util.Collections.synchronizedList(mutableListOf<LongArray>())
        val threads = (1..8).map { Thread { results.add(shared.project(v)) } }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(8, results.size)
        results.forEach { assertArrayEquals(expected, it) }
    }
}
