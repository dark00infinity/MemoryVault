package com.memoryvault.app.core.common.date

import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToLong

/**
 * Adds how far each date in a text is from today, for example "Due date: 12 October 2026
 * (tomorrow)". Small language models are poor at date arithmetic but good at reading a label,
 * so the comparison is done here and the model only has to read it ("is my bill overdue?").
 */
@Singleton
class DateAnnotator @Inject constructor(
    private val resolver: DateResolver,
    private val labeler: RelativeDateLabeler,
) {

    fun annotate(text: String, nowMillis: Long = System.currentTimeMillis()): String {
        val dates = resolver.findExplicitDates(text, nowMillis, DateResolver.YearRule.NEAREST)
        if (dates.isEmpty()) return text
        val today = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val out = StringBuilder(text.length + dates.size * 16)
        var last = 0
        for (date in dates) {
            out.append(text, last, date.end)
            out.append(" (").append(labeler.label(daysBetween(today, date.dayStartMillis))).append(')')
            last = date.end
        }
        out.append(text, last, text.length)
        return out.toString()
    }

    // Whole days even across a daylight saving change (a day can be 23 or 25 hours long).
    private fun daysBetween(from: Long, to: Long): Long = ((to - from) / DAY_MILLIS.toDouble()).roundToLong()

    private companion object {
        const val DAY_MILLIS = 24L * 60 * 60 * 1000
    }
}
