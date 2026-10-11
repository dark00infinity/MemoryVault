package com.memoryvault.app.ml.ocr

/** Picks the bitmap size for drawing a PDF page before text recognition. */
object PdfPageSizing {

    /** PDF pages are measured in points (1/72 inch); 2x gives about 144 dpi, plenty for OCR. */
    const val TARGET_SCALE = 2f

    /** Longest side allowed, so a huge page cannot exhaust memory. */
    const val MAX_SIDE = 2400

    fun renderSize(pageWidth: Int, pageHeight: Int, maxSide: Int = MAX_SIDE): Pair<Int, Int> {
        if (pageWidth <= 0 || pageHeight <= 0) return 1 to 1
        val longest = maxOf(pageWidth, pageHeight)
        val scale = minOf(TARGET_SCALE, maxSide.toFloat() / longest)
        val width = (pageWidth * scale).toInt().coerceAtLeast(1)
        val height = (pageHeight * scale).toInt().coerceAtLeast(1)
        return width to height
    }
}
