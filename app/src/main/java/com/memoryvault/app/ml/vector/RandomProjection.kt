package com.memoryvault.app.ml.vector

import java.util.Random
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Random hyperplane projection (sign-LSH / a restricted case of hyperdimensional
 * "bundling"): projects a dense float embedding into a compact binary code whose
 * Hamming distance approximates cosine similarity between the source vectors.
 * The hyperplanes are generated deterministically from a fixed seed rather than
 * stored, so no extra persistence is needed to keep codes comparable across runs.
 * Hyperplanes are sized to the embedding dimension on first use.
 */
@Singleton
class RandomProjection @Inject constructor() {

    private val bits = 2048

    @Volatile
    private var planes: Array<FloatArray>? = null

    private fun planesFor(dims: Int): Array<FloatArray> {
        planes?.takeIf { it[0].size == dims }?.let { return it }
        return synchronized(this) {
            planes?.takeIf { it[0].size == dims } ?: run {
                val rnd = Random(SEED)
                Array(bits) { FloatArray(dims) { rnd.nextGaussian().toFloat() } }.also { planes = it }
            }
        }
    }

    /** Packs [bits] sign bits into a LongArray of size bits/64. */
    fun project(vector: FloatArray): LongArray {
        val planes = planesFor(vector.size)
        val words = LongArray(bits / 64)
        for (i in 0 until bits) {
            val plane = planes[i]
            var dot = 0f
            for (j in vector.indices) dot += vector[j] * plane[j]
            if (dot >= 0f) words[i / 64] = words[i / 64] or (1L shl (i % 64))
        }
        return words
    }

    fun hammingDistance(a: LongArray, b: LongArray): Int {
        var dist = 0
        for (i in a.indices) dist += java.lang.Long.bitCount(a[i] xor b[i])
        return dist
    }

    companion object {
        private const val SEED = 42L
    }
}
