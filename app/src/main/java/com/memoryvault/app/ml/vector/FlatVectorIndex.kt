package com.memoryvault.app.ml.vector

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * An exact, in-memory nearest-neighbour index for vectors of one length, built for phones.
 *
 * Every vector is kept as one signed byte per dimension plus a scale, so 50,000 chunks of 768
 * dimensions take about 40 MB in a single array instead of the 330 MB a list of float objects
 * needs (a phone gives an app 256 MB of heap). A search is one pass over that array: exact, with
 * no hash codes to build or to miss the right item, and results ordered by cosine similarity.
 *
 * Embeddings of sentences share a large common part, which makes a few short, generic items look
 * close to every question. Once there are enough vectors, the average vector is subtracted before
 * comparing. The subtraction is done by algebra on three stored numbers per vector, so no second
 * copy of the data is needed.
 *
 * Not thread safe: [VectorStore] serialises all calls.
 */
class FlatVectorIndex(val dimensions: Int, initialCapacity: Int = 256) {

    private var codes = ByteArray(initialCapacity * dimensions)
    private var scales = FloatArray(initialCapacity)

    /** The stored vector dotted with the average vector, and its squared length, as stored (quantised). */
    private var dotWithCentre = FloatArray(initialCapacity)
    private var squaredLength = FloatArray(initialCapacity)

    private var chunkIds = arrayOfNulls<String>(initialCapacity)
    private var fileIds = arrayOfNulls<String>(initialCapacity)
    private val slotOfChunk = HashMap<String, Int>()

    var size = 0
        private set

    private var centre: FloatArray? = null
    private var centreSquared = 0f
    private var centreBasis = 0

    class Hit(val chunkId: String, val fileId: String, val score: Float)

    /** Adds [vector], replacing any vector already stored for [chunkId]. Vectors of another length are ignored. */
    fun add(chunkId: String, fileId: String, vector: FloatArray) {
        if (vector.size != dimensions) return
        slotOfChunk[chunkId]?.let { removeSlot(it) }
        ensureCapacity(size + 1)
        val slot = size++
        store(slot, chunkId, fileId, vector)
        slotOfChunk[chunkId] = slot
        maintainCentre()
    }

    /** Removes every vector of [fileId]. */
    fun removeFile(fileId: String) {
        var slot = 0
        while (slot < size) {
            if (fileIds[slot] == fileId) removeSlot(slot) else slot++
        }
        refreshCentreAfterRemoval()
    }

    /**
     * The average was taken over the collection as it was. After deletions it no longer describes what
     * is left: with too few vectors it is dropped, and once the collection has halved it is taken again.
     */
    private fun refreshCentreAfterRemoval() {
        if (centre == null) return
        if (size < MIN_VECTORS_FOR_CENTERING || size <= centreBasis / 2) recomputeCentre()
    }

    private fun removeSlot(slot: Int) {
        val last = size - 1
        slotOfChunk.remove(chunkIds[slot])
        if (slot != last) {
            System.arraycopy(codes, last * dimensions, codes, slot * dimensions, dimensions)
            scales[slot] = scales[last]
            dotWithCentre[slot] = dotWithCentre[last]
            squaredLength[slot] = squaredLength[last]
            chunkIds[slot] = chunkIds[last]
            fileIds[slot] = fileIds[last]
            slotOfChunk[chunkIds[slot]!!] = slot
        }
        chunkIds[last] = null
        fileIds[last] = null
        size = last
    }

    private fun store(slot: Int, chunkId: String, fileId: String, vector: FloatArray) {
        var peak = 0f
        for (x in vector) peak = max(peak, abs(x))
        val scale = if (peak > 0f) peak / 127f else 1f
        val base = slot * dimensions
        var length = 0f
        var withCentre = 0f
        val c = centre
        for (j in 0 until dimensions) {
            val q = (vector[j] / scale).roundToInt().coerceIn(-127, 127)
            codes[base + j] = q.toByte()
            val x = q * scale
            length += x * x
            if (c != null) withCentre += x * c[j]
        }
        scales[slot] = scale
        squaredLength[slot] = length
        dotWithCentre[slot] = withCentre
        chunkIds[slot] = chunkId
        fileIds[slot] = fileId
    }

    private fun ensureCapacity(needed: Int) {
        if (needed <= scales.size) return
        val capacity = max(needed, scales.size + scales.size / 2 + 16)
        codes = codes.copyOf(capacity * dimensions)
        scales = scales.copyOf(capacity)
        dotWithCentre = dotWithCentre.copyOf(capacity)
        squaredLength = squaredLength.copyOf(capacity)
        chunkIds = chunkIds.copyOf(capacity)
        fileIds = fileIds.copyOf(capacity)
    }

    /** The first average once there are enough vectors, then a fresh one each time the collection has doubled. */
    private fun maintainCentre() {
        val first = centre == null && size >= MIN_VECTORS_FOR_CENTERING
        val doubled = centre != null && size >= centreBasis * 2
        if (first || doubled) recomputeCentre()
    }

    /** Recomputes the average vector and the numbers that depend on it. One pass over the data. */
    fun recomputeCentre() {
        if (size < MIN_VECTORS_FOR_CENTERING) {
            centre = null
            centreSquared = 0f
            centreBasis = 0
            return
        }
        val sum = FloatArray(dimensions)
        for (slot in 0 until size) {
            val base = slot * dimensions
            val scale = scales[slot]
            for (j in 0 until dimensions) sum[j] += codes[base + j] * scale
        }
        var squared = 0f
        for (j in 0 until dimensions) {
            sum[j] /= size
            squared += sum[j] * sum[j]
        }
        for (slot in 0 until size) {
            val base = slot * dimensions
            var dot = 0f
            for (j in 0 until dimensions) dot += codes[base + j] * sum[j]
            dotWithCentre[slot] = dot * scales[slot]
        }
        centre = sum
        centreSquared = squared
        centreBasis = size
    }

    /** The [topK] stored vectors most similar to [query], best first. */
    fun search(query: FloatArray, topK: Int): List<Hit> {
        if (query.size != dimensions || size == 0 || topK <= 0) return emptyList()
        val c = centre
        var queryLength = 0f
        var queryWithCentre = 0f
        for (j in 0 until dimensions) {
            queryLength += query[j] * query[j]
            if (c != null) queryWithCentre += query[j] * c[j]
        }
        // Length of the question after the average is taken out (or its plain length without one).
        val queryDenominator = if (c != null) sqrt(max(queryLength - 2 * queryWithCentre + centreSquared, EPSILON)) else sqrt(max(queryLength, EPSILON))

        val k = minOf(topK, size)
        val bestScore = FloatArray(k) { Float.NEGATIVE_INFINITY }
        val bestSlot = IntArray(k)
        var worst = 0 // position of the lowest score kept so far
        val dims = dimensions

        for (slot in 0 until size) {
            val base = slot * dims
            var dot = 0f
            var j = 0
            // Four at a time: the loop is the cost of a search, and this lets the compiler keep the sums in registers.
            var a = 0f
            var b = 0f
            while (j + 3 < dims) {
                a += codes[base + j] * query[j] + codes[base + j + 1] * query[j + 1]
                b += codes[base + j + 2] * query[j + 2] + codes[base + j + 3] * query[j + 3]
                j += 4
            }
            dot = a + b
            while (j < dims) {
                dot += codes[base + j] * query[j]
                j++
            }
            val scale = scales[slot]
            val dotWithQuery = dot * scale
            val score = if (c != null) {
                val denominatorX = sqrt(max(squaredLength[slot] - 2 * dotWithCentre[slot] + centreSquared, EPSILON))
                (dotWithQuery - dotWithCentre[slot] - queryWithCentre + centreSquared) / (denominatorX * queryDenominator)
            } else {
                dotWithQuery / (sqrt(max(squaredLength[slot], EPSILON)) * queryDenominator)
            }
            if (score > bestScore[worst]) {
                bestScore[worst] = score
                bestSlot[worst] = slot
                worst = 0
                for (i in 1 until k) if (bestScore[i] < bestScore[worst]) worst = i
            }
        }

        return (0 until k)
            .filter { bestScore[it] != Float.NEGATIVE_INFINITY }
            .sortedByDescending { bestScore[it] }
            .map { Hit(chunkIds[bestSlot[it]]!!, fileIds[bestSlot[it]]!!, bestScore[it]) }
    }

    companion object {
        /** Below this many vectors an average says little, so vectors are compared as they are. */
        const val MIN_VECTORS_FOR_CENTERING = 8

        private const val EPSILON = 1e-12f
    }
}
