package com.memoryvault.app.ml.ocr

/** A rectangle in pixels: [left, right) by [top, bottom). */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/**
 * Reading very small print in a large photo. Text recognition works best when a character is at least about 16 pixels
 * high. A 12-megapixel photo of a receipt is brought down to [ImageSizing.MAX_SIDE] pixels to keep memory in check,
 * which can shrink fine print below that. When the lines found in the shrunken image are that small *and* the photo had
 * been shrunk, the original is read again in tiles, each at full resolution.
 */
object OcrTiling {

    /** Below this height in pixels a recognised line is too small to be read reliably. */
    const val MIN_LINE_HEIGHT = 16

    /** Share of a tile's width and height that the next tile covers again, so a line cut by an edge is whole in one of them. */
    const val OVERLAP = 0.10

    /** The middle value of [heights], or 0 when there are none. */
    fun medianHeight(heights: List<Int>): Int {
        if (heights.isEmpty()) return 0
        val sorted = heights.sorted()
        return sorted[sorted.size / 2]
    }

    /**
     * Whether to read the original again in tiles: the lines found were small, and the photo had been shrunk, so the
     * original has more pixels per character. [shrinkFactor] is original longest side / decoded longest side.
     */
    fun needsFullResolution(lineHeights: List<Int>, shrinkFactor: Double): Boolean =
        lineHeights.isNotEmpty() && shrinkFactor > 1.05 && medianHeight(lineHeights) < MIN_LINE_HEIGHT

    /**
     * Splits a [width] x [height] image into a grid of tiles in reading order (top to bottom, left to right). The grid is
     * at least 2 x 2 and has more columns or rows when a tile would otherwise be longer than [maxTileSide]. Neighbouring
     * tiles overlap by [overlap] of a tile. Every pixel is in at least one tile and no tile leaves the image.
     */
    fun tiles(width: Int, height: Int, maxTileSide: Int = ImageSizing.MAX_SIDE, overlap: Double = OVERLAP): List<PixelRect> {
        if (width <= 0 || height <= 0) return emptyList()
        val columns = maxOf(2, tilesNeeded(width, maxTileSide, overlap))
        val rows = maxOf(2, tilesNeeded(height, maxTileSide, overlap))
        // A tile is its share of the image plus the overlap, so that [columns] of them cover the width.
        val tileWidth = minOf(width, (width / (columns - (columns - 1) * overlap)).toInt() + 1)
        val tileHeight = minOf(height, (height / (rows - (rows - 1) * overlap)).toInt() + 1)
        val stepX = if (columns == 1) 0 else (width - tileWidth) / (columns - 1)
        val stepY = if (rows == 1) 0 else (height - tileHeight) / (rows - 1)
        return buildList {
            for (row in 0 until rows) {
                for (column in 0 until columns) {
                    val left = if (column == columns - 1) width - tileWidth else column * stepX
                    val top = if (row == rows - 1) height - tileHeight else row * stepY
                    add(PixelRect(left, top, left + tileWidth, top + tileHeight))
                }
            }
        }
    }

    /**
     * The text of the tiles (given in reading order) as one text. A line cut by the overlap shows up whole in the tile
     * that holds it and is repeated in the next one, so a line that is exactly the same as one already kept from the
     * previous tile is dropped.
     */
    fun merge(tileTexts: List<String>): String {
        val kept = ArrayList<String>()
        var previousTile = emptySet<String>()
        for (text in tileTexts) {
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            for (line in lines) if (line !in previousTile) kept.add(line)
            previousTile = lines.toSet()
        }
        return kept.joinToString("\n")
    }

    /** How much readable text a result holds: letters and digits. Used to keep the better of two readings. */
    fun readableCharacters(text: String): Int = text.count { it.isLetterOrDigit() }

    /** The fewest tiles, overlapping by [overlap], that cover [length] pixels with none longer than [maxTileSide]. */
    private fun tilesNeeded(length: Int, maxTileSide: Int, overlap: Double): Int =
        kotlin.math.ceil((length.toDouble() / maxTileSide - overlap) / (1 - overlap)).toInt().coerceAtLeast(1)
}
