package com.memoryvault.app.core.common.util

import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Adds how far each date in a text is from today, e.g. "Due date: 12 October 2026 (tomorrow)".
 * Small language models are poor at date arithmetic but good at reading a label, so the
 * comparison is done here and the model only has to read it ("is my bill overdue?").
 */
class DateAnnotator(private val parser: RelativeDateParser = RelativeDateParser()) {

    fun annotate(text: String, nowMillis: Long = System.currentTimeMillis()): String {
        val spans = parser.findDates(text, nowMillis)
        if (spans.isEmpty()) return text
        val today = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val out = StringBuilder(text.length + spans.size * 14)
        var last = 0
        for (span in spans) {
            out.append(text, last, span.end)
            out.append(" (").append(label(daysBetween(today, span.dayStartMillis))).append(')')
            last = span.end
        }
        out.append(text, last, text.length)
        return out.toString()
    }

    private fun daysBetween(from: Long, to: Long): Long = ((to - from) / DAY_MILLIS.toDouble()).roundToLong()

    private fun label(days: Long): String = when {
        days == 0L -> "today"
        days == 1L -> "tomorrow"
        days == -1L -> "yesterday"
        days > 1 -> "in $days days"
        else -> "${abs(days)} days ago"
    }

    private companion object {
        const val DAY_MILLIS = 24L * 60 * 60 * 1000
    }
}
