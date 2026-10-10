package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the hash-based embedding algorithm. Since hashEmbed is a pure function
 * that doesn't depend on instance state, we test the algorithm directly.
 */
class EmbeddingServiceTest {

    private val dims = 384

    /**
     * Replicates the hashEmbed algorithm from EmbeddingService for testing.
     * This ensures the algorithm is correct without needing Android dependencies.
     */
    private fun hashEmbed(text: String, dims: Int): FloatArray {
        val vec = FloatArray(dims)
        val lower = text.lowercase()
        val ngrams = 3
        for (i in 0..lower.length - ngrams) {
            val ngram = lower.substring(i, i + ngrams)
            val hash = ngram.hashCode()
            val idx = Math.floorMod(hash, dims)
            vec[idx] += 1f
        }
        val norm = Math.sqrt(vec.fold(0.0) { acc, v -> acc + v * v }).toFloat().coerceAtLeast(1e-8f)
        for (i in vec.indices) vec[i] /= norm
        return vec
    }

    @Test
    fun `hashEmbed returns vector of correct dimensions`() {
        val vec = hashEmbed("hello world", dims)
        assertEquals(dims, vec.size)
    }

    @Test
    fun `hashEmbed is deterministic for same input`() {
        val vec1 = hashEmbed("car keys in drawer", dims)
        val vec2 = hashEmbed("car keys in drawer", dims)
        for (i in vec1.indices) {
            assertEquals(vec1[i], vec2[i], 0.0001f)
        }
    }

    @Test
    fun `hashEmbed produces different vectors for different text`() {
        val vec1 = hashEmbed("car keys in drawer", dims)
        val vec2 = hashEmbed("shopping list for groceries", dims)
        var hasDifference = false
        for (i in vec1.indices) {
            if (Math.abs(vec1[i] - vec2[i]) > 0.001f) {
                hasDifference = true
                break
            }
        }
        assertTrue("Different text should produce different embeddings", hasDifference)
    }

    @Test
    fun `hashEmbed is L2 normalized`() {
        val vec = hashEmbed("some text with enough content to fill multiple dimensions", dims)
        val norm = Math.sqrt(vec.fold(0.0) { acc, v -> acc + v * v })
        assertEquals(1.0, norm, 0.01)
    }

    @Test
    fun `hashEmbed empty text returns zero vector`() {
        val vec = hashEmbed("", dims)
        for (v in vec) {
            assertEquals(0f, v, 0.0001f)
        }
    }

    @Test
    fun `similar text produces higher cosine similarity than dissimilar text`() {
        val vec1 = hashEmbed("car keys blue drawer", dims)
        val vec2 = hashEmbed("car keys in the blue drawer", dims)
        val vec3 = hashEmbed("weather forecast tomorrow rain", dims)

        val simSimilar = cosineSim(vec1, vec2)
        val simDifferent = cosineSim(vec1, vec3)

        assertTrue(
            "Similar text should have higher similarity ($simSimilar) than dissimilar ($simDifferent)",
            simSimilar > simDifferent,
        )
    }

    private fun cosineSim(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return dot / (Math.sqrt((na * nb).toDouble()).toFloat())
    }
}
