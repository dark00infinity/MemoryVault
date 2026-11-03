package com.memoryvault.app.ml.ocr

/** Keeps very large photos from exhausting memory when they are decoded for text recognition. */
object ImageSizing {

    /** Longest side, in pixels, that text recognition needs; larger photos are decoded smaller. */
    const val MAX_SIDE = 3000

    /**
     * The BitmapFactory inSampleSize (a power of two, at least 1) that brings the longest side of
     * a [width] x [height] image to at most [maxSide]. Invalid sizes give 1.
     */
    fun sampleSize(width: Int, height: Int, maxSide: Int = MAX_SIDE): Int {
        if (width <= 0 || height <= 0 || maxSide <= 0) return 1
        val longest = maxOf(width, height)
        var sample = 1
        while (longest / sample > maxSide) sample *= 2
        return sample
    }

    /**
     * The largest power-of-two inSampleSize that still leaves the longest side at [maxSide] pixels or more (at least 1).
     * Decoding with it and then scaling down to exactly [maxSide] (see [scaledSize]) keeps more detail than the largest
     * factor that fits under the limit: a 4080-pixel photo is scaled to 3000, not halved to 2040.
     */
    fun sampleSizeAtLeast(width: Int, height: Int, maxSide: Int = MAX_SIDE): Int {
        if (width <= 0 || height <= 0 || maxSide <= 0) return 1
        val longest = maxOf(width, height)
        var sample = 1
        while (longest / (sample * 2) >= maxSide) sample *= 2
        return sample
    }

    /** [width] x [height] reduced so that the longest side is exactly [maxSide], or unchanged if it is not longer. */
    fun scaledSize(width: Int, height: Int, maxSide: Int = MAX_SIDE): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (width <= 0 || height <= 0 || maxSide <= 0 || longest <= maxSide) return width to height
        val ratio = maxSide.toDouble() / longest
        return maxOf(1, Math.round(width * ratio).toInt()) to maxOf(1, Math.round(height * ratio).toInt())
    }
}
