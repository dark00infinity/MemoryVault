package com.memoryvault.app.feature_viewer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.data.room.FactEntity
import com.memoryvault.app.ml.facts.CandidateExtractor
import com.memoryvault.app.ml.facts.CandidateKind
import com.memoryvault.app.ml.ocr.OcrLayoutResult
import com.memoryvault.app.ml.ocr.OcrLine
import java.util.Locale

/**
 * Pure pixel-level utilities for:
 * 1) Mapping verified answer tokens / query keywords onto OCR bounding boxes ([matchingBoxes]).
 * 2) Identifying sensitive regions (phone, email, IDs, amounts) and masking them on a copy
 *    for one-tap Clean Share ([sensitiveLines], [redactBitmap]).
 */
object ShareRedactor {

    /** Normalized [0..1] rectangles overlapping any query/answer term inside [ocr]. */
    fun matchingBoxes(ocr: OcrLayoutResult?, terms: List<String>): List<RectF> {
        if (ocr == null || ocr.width <= 0 || ocr.height <= 0 || terms.isEmpty()) return emptyList()
        val cleanTerms = terms
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.length >= 2 }
            .distinct()
        if (cleanTerms.isEmpty()) return emptyList()

        val w = ocr.width.toFloat()
        val h = ocr.height.toFloat()
        val out = ArrayList<RectF>()
        for (line in ocr.lines) {
            val lower = line.text.lowercase(Locale.ROOT)
            val compact = lower.replace(",", "")
            val hits = cleanTerms.count { term ->
                val compactTerm = term.replace(",", "")
                term in lower || (compactTerm.length >= 3 && compactTerm in compact)
            }
            if (hits > 0) {
                out.add(
                    RectF(
                        (line.left / w).coerceIn(0f, 1f),
                        (line.top / h).coerceIn(0f, 1f),
                        (line.right / w).coerceIn(0f, 1f),
                        (line.bottom / h).coerceIn(0f, 1f),
                    ),
                )
            }
        }
        return out
    }

    /** Extracts meaningful lookup tokens from an answer + highlight words for Viewer provenance. */
    fun termsFromAnswer(answer: String, highlightWords: List<String>): List<String> {
        val tokens = LinkedHashSet<String>()
        // Prioritize concrete numbers, IDs, and quoted/alphanumeric codes from the answer.
        ANSWER_VALUE_TOKEN.findAll(answer).forEach { m ->
            val t = m.value.trim().trimEnd('.', ',', ':', ';')
            if (t.length >= 3) tokens.add(t)
        }
        if (tokens.isEmpty()) {
            highlightWords.filter { it.length >= 3 }.take(4).forEach { tokens.add(it) }
        } else {
            highlightWords.filter { it.length >= 4 }.take(2).forEach { tokens.add(it) }
        }
        return tokens.take(8)
    }

    /** OCR lines holding sensitive personal or financial values (IDs, phone, email, amounts). */
    fun sensitiveLines(
        ocr: OcrLayoutResult?,
        facts: List<FactEntity>,
        dateResolver: DateResolver?,
    ): List<OcrLine> {
        if (ocr == null || ocr.lines.isEmpty()) return emptyList()
        val sensitiveTexts = HashSet<String>()
        for (fact in facts) {
            if (fact.role in SENSITIVE_FACT_ROLES && fact.valueText.isNotBlank()) {
                sensitiveTexts.add(fact.valueText.trim().lowercase(Locale.ROOT))
            }
        }
        val extractor = CandidateExtractor(dateResolver)
        for (line in ocr.lines) {
            for (c in extractor.extract(line.text)) {
                if (c.kind in SENSITIVE_KINDS) {
                    sensitiveTexts.add(c.text.trim().lowercase(Locale.ROOT))
                }
            }
        }
        if (sensitiveTexts.isEmpty()) return emptyList()
        return ocr.lines.filter { line ->
            val lower = line.text.lowercase(Locale.ROOT)
            sensitiveTexts.any { s -> s in lower }
        }
    }

    /** Returns a redacted copy of [source] with solid black bars painted over [linesToHide]. */
    fun redactBitmap(
        source: Bitmap,
        linesToHide: List<OcrLine>,
        ocrWidth: Int,
        ocrHeight: Int,
    ): Bitmap {
        val copy = source.copy(Bitmap.Config.ARGB_8888, true)
        if (linesToHide.isEmpty() || ocrWidth <= 0 || ocrHeight <= 0) return copy
        val canvas = Canvas(copy)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }
        val scaleX = copy.width.toFloat() / ocrWidth
        val scaleY = copy.height.toFloat() / ocrHeight
        for (line in linesToHide) {
            val padX = (line.height * 0.25f * scaleX).coerceAtLeast(4f)
            val padY = (line.height * 0.15f * scaleY).coerceAtLeast(3f)
            val rect = RectF(
                (line.left * scaleX - padX).coerceAtLeast(0f),
                (line.top * scaleY - padY).coerceAtLeast(0f),
                (line.right * scaleX + padX).coerceAtMost(copy.width.toFloat()),
                (line.bottom * scaleY + padY).coerceAtMost(copy.height.toFloat()),
            )
            canvas.drawRect(rect, paint)
        }
        return copy
    }

    private val SENSITIVE_KINDS = setOf(
        CandidateKind.PHONE,
        CandidateKind.EMAIL,
        CandidateKind.IDENTIFIER,
        CandidateKind.AMOUNT,
    )

    private val SENSITIVE_FACT_ROLES = setOf(
        "phone",
        "email",
        "account_number",
        "policy_number",
        "reference_number",
        "amount_due",
        "amount_paid",
    )

    private val ANSWER_VALUE_TOKEN = Regex("""[A-Za-z0-9]*(?:\d+[A-Za-z0-9.,:/\-]*)[A-Za-z0-9]*""")
}
