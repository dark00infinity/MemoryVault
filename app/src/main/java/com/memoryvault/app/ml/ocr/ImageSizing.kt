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
}
