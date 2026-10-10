package com.memoryvault.app.ml.vector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RandomProjectionTest {

    private val projection = RandomProjection()
    private val dims = 384

    private fun randomVector(seed: Int): FloatArray {
        val rnd = Random(seed)
        return FloatArray(dims) { rnd.nextFloat() * 2f - 1f }
    }

    @Test
    fun `identical vectors produce identical codes`() {
        val v = randomVector(1)
        assertEquals(projection.hammingDistance(projection.project(v), projection.project(v)), 0)
    }

    @Test
    fun `is deterministic across separate instances`() {
        val v = randomVector(2)
        val other = RandomProjection()
        assertEquals(projection.project(v).toList(), other.project(v).toList())
    }

    @Test
    fun `near-identical vectors have small hamming distance`() {
        val v1 = randomVector(3)
        val v2 = v1.map { it + 0.001f }.toFloatArray()
        val dist = projection.hammingDistance(projection.project(v1), projection.project(v2))
        assertTrue("Near-identical vectors should have a small Hamming distance, got $dist", dist < 50)
    }

    @Test
    fun `orthogonal-ish random vectors have roughly half bits differing`() {
        val v1 = randomVector(10)
        val v2 = randomVector(20)
        val dist = projection.hammingDistance(projection.project(v1), projection.project(v2))
        // Two unrelated vectors should land near 50% Hamming distance (random-hyperplane LSH property).
        assertTrue("Expected roughly half of 2048 bits to differ, got $dist", dist in 800..1248)
    }

    @Test
    fun `hamming distance approximates angular distance ordering`() {
        // A vector close to v1 (small angle) should have a smaller Hamming distance
        // to v1's code than an unrelated vector does.
        val v1 = randomVector(42)
        val vClose = v1.map { it + 0.01f }.toFloatArray()
        val vFar = randomVector(99)

        val code1 = projection.project(v1)
        val distClose = projection.hammingDistance(code1, projection.project(vClose))
        val distFar = projection.hammingDistance(code1, projection.project(vFar))

        assertTrue("Close vector should hash nearer than an unrelated one", distClose < distFar)
    }
}
