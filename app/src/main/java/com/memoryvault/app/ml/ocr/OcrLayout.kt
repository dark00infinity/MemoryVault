package com.memoryvault.app.ml.ocr

import com.google.mlkit.vision.text.Text
import kotlin.math.abs

/** One recognised text line with its image-space bounding rectangle. */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val centerY: Double get() = (top + bottom) / 2.0
}

/**
 * Rebuilds horizontal reading rows from OCR line bounding boxes.
 *
 * ML Kit's default `Text.text` groups by block, which splits multi-column screens (ride fares,
 * receipts, bills, tickets) into separate blocks so labels and prices appear dozens of lines
 * apart. Grouping lines whose vertical bands overlap and sorting left-to-right keeps each row
 * together ("Go Intercity  ₹4,608.40").
 */
object OcrLayout {

    private const val CENTER_TOLERANCE = 0.55
    private const val OVERLAP_MIN = 0.45

    private val MISREAD_RUPEE = Regex(
        """(^|[\s(\[])[TZFz](?=(?:\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?\b|\d{2,}\.\d{2}\b|\d+(?:\.\d{1,2})?\s*(?i:lakh|lac|crore|cr\b|\/m\b|\/mo\b|off\b|promotion\b|onwards\b)))""",
    )

    fun format(result: Text): String = formatWithLines(result).first

    fun formatWithLines(result: Text): Pair<String, List<OcrLine>> {
        val lines = extractLines(result)
        return if (lines.isEmpty()) normalizeRupeePrefix(result.text) to emptyList()
        else formatLines(lines) to orderLines(lines)
    }

    fun extractLines(result: Text): List<OcrLine> = result.textBlocks
        .flatMap { it.lines }
        .mapNotNull { line ->
            val text = normalizeRupeePrefix(line.text.trim())
            val box = line.boundingBox
            if (text.isEmpty() || box == null) null
            else OcrLine(text, box.left, box.top, box.right, box.bottom)
        }

    internal fun normalizeRupeePrefix(text: String): String =
        MISREAD_RUPEE.replace(text) { match -> "${match.groupValues[1]}₹" }

    fun formatLines(lines: List<OcrLine>): String {
        val rows = groupRows(lines)
        if (rows.isEmpty()) return ""
        return rows.joinToString("\n") { row ->
            row.sortedBy { it.left }.joinToString("  ") { normalizeRupeePrefix(it.text.trim()) }
        }
    }

    fun orderLines(lines: List<OcrLine>): List<OcrLine> = groupRows(lines).flatMap { row -> row.sortedBy { it.left } }

    private fun groupRows(lines: List<OcrLine>): List<List<OcrLine>> {
        val clean = lines.filter { it.text.isNotBlank() }
        if (clean.isEmpty()) return emptyList()
        val sorted = clean.sortedWith(compareBy<OcrLine> { it.centerY }.thenBy { it.left })
        val rows = ArrayList<MutableList<OcrLine>>()
        var rowTop = 0
        var rowBottom = 0
        var rowCenter = 0.0
        var rowHeight = 1

        for (line in sorted) {
            if (rows.isEmpty()) {
                rows.add(mutableListOf(line))
                rowTop = line.top
                rowBottom = line.bottom
                rowCenter = line.centerY
                rowHeight = line.height
                continue
            }
            val minH = minOf(rowHeight, line.height).coerceAtLeast(1)
            val overlap = minOf(rowBottom, line.bottom) - maxOf(rowTop, line.top)
            val sameRow = abs(line.centerY - rowCenter) <= minH * CENTER_TOLERANCE ||
                overlap >= minH * OVERLAP_MIN
            if (sameRow) {
                val current = rows.last()
                current.add(line)
                rowTop = minOf(rowTop, line.top)
                rowBottom = maxOf(rowBottom, line.bottom)
                rowCenter = current.map { it.centerY }.average()
                rowHeight = current.map { it.height }.average().toInt().coerceAtLeast(1)
            } else {
                rows.add(mutableListOf(line))
                rowTop = line.top
                rowBottom = line.bottom
                rowCenter = line.centerY
                rowHeight = line.height
            }
        }

        return rows.map { row ->
            row.sortedWith(compareBy<OcrLine> { it.left }.thenBy { it.top })
                .map { it.copy(text = normalizeRupeePrefix(it.text.trim())) }
        }
    }
}
