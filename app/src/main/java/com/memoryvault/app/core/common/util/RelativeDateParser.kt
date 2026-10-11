package com.memoryvault.app.core.common.util

import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Recognizes date phrases in a search query and turns them into an epoch-millis range
 * used to find memories captured then. Understands "today", "yesterday", "N days ago",
 * "last friday", "last/this week", "last/this month" and explicit days such as
 * "12 oct", "oct 12th" or "12 october 2025". No Android dependencies so it's plain-JVM
 * testable.
 */
@Singleton
class RelativeDateParser @Inject constructor() {

    fun parse(query: String, nowMillis: Long = System.currentTimeMillis()): LongRange? {
        val lower = query.lowercase()
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }

        return when {
            "day before yesterday" in lower -> dayRange(now, daysAgo = 2)
            "yesterday" in lower -> dayRange(now, daysAgo = 1)
            "today" in lower -> dayRange(now, daysAgo = 0)
            DAYS_AGO.containsMatchIn(lower) ->
                dayRange(now, daysAgo = DAYS_AGO.find(lower)!!.groupValues[1].toInt())
            LAST_WEEKDAY.containsMatchIn(lower) -> lastWeekdayRange(now, lower)
            else -> explicitDayRange(now, lower) ?: periodRange(now, lower)
        }
    }

    private fun periodRange(now: Calendar, lower: String): LongRange? {
        return when {
            "last week" in lower -> weekRange(now, weeksAgo = 1)
            "this week" in lower -> weekRange(now, weeksAgo = 0)
            "last month" in lower -> monthRange(now, monthsAgo = 1)
            "this month" in lower -> monthRange(now, monthsAgo = 0)
            else -> null
        }
    }

    private fun lastWeekdayRange(now: Calendar, lower: String): LongRange {
        val target = WEEKDAYS.getValue(LAST_WEEKDAY.find(lower)!!.groupValues[1].take(3))
        val daysAgo = ((now.get(Calendar.DAY_OF_WEEK) - target + 6) % 7) + 1 // 1..7, never today
        return dayRange(now, daysAgo)
    }

    /** A date found in free text: [start, end) are character offsets, [dayStartMillis] is local midnight. */
    data class DatedSpan(val start: Int, val end: Int, val dayStartMillis: Long)

    /**
     * Finds explicit days such as "12 October 2026" or "oct 12" in document text. Without a
     * year the occurrence nearest to now wins, so "due 30 November" read in October means this year.
     */
    fun findDates(text: String, nowMillis: Long = System.currentTimeMillis()): List<DatedSpan> {
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val found = ArrayList<DatedSpan>()
        fun add(m: MatchResult, day: String, monthName: String, year: String) {
            val month = MONTHS[monthName.lowercase().take(3)] ?: return
            val d = day.toInt()
            val chosen = if (year.isNotEmpty()) {
                dayAt(now, year.toInt(), month, d)
            } else {
                (-1..1).mapNotNull { dayAt(now, now.get(Calendar.YEAR) + it, month, d) }
                    .minByOrNull { kotlin.math.abs(it.timeInMillis - nowMillis) }
            } ?: return
            found.add(DatedSpan(m.range.first, m.range.last + 1, chosen.timeInMillis))
        }
        DAY_MONTH_ANY.findAll(text).forEach { add(it, it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
        MONTH_DAY_ANY.findAll(text).forEach { add(it, it.groupValues[2], it.groupValues[1], it.groupValues[3]) }
        // The two patterns can match the same text; keep the first of any overlapping pair.
        val result = ArrayList<DatedSpan>()
        for (span in found.sortedBy { it.start }) {
            if (result.isEmpty() || span.start >= result.last().end) result.add(span)
        }
        return result
    }

    private fun dayAt(now: Calendar, year: Int, month: Int, day: Int): Calendar? =
        (startOfDay(now)).apply {
            isLenient = false
            set(year, month, day)
        }.let { c -> runCatching { c.timeInMillis; c }.getOrNull() }

    /** "12 oct", "oct 12th", "12 october 2025". Without a year, the latest such day not after now. */
    private fun explicitDayRange(now: Calendar, lower: String): LongRange? {
        val dayFirst = DAY_MONTH.find(lower)
        val monthFirst = MONTH_DAY.find(lower)
        val (day, monthName, year) = when {
            dayFirst != null -> Triple(dayFirst.groupValues[1], dayFirst.groupValues[2], dayFirst.groupValues[3])
            monthFirst != null -> Triple(monthFirst.groupValues[2], monthFirst.groupValues[1], monthFirst.groupValues[3])
            else -> return null
        }
        val month = MONTHS[monthName.take(3)] ?: return null
        fun candidate(y: Int): Calendar? = dayAt(now, y, month, day.toInt())

        val chosen = if (year.isNotEmpty()) {
            candidate(year.toInt())
        } else {
            val thisYear = candidate(now.get(Calendar.YEAR))
            if (thisYear != null && thisYear.timeInMillis <= now.timeInMillis) thisYear
            else candidate(now.get(Calendar.YEAR) - 1)
        } ?: return null
        val end = (chosen.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        return chosen.timeInMillis until end.timeInMillis
    }

    private fun dayRange(now: Calendar, daysAgo: Int): LongRange {
        val start = startOfDay(now).apply { add(Calendar.DAY_OF_YEAR, -daysAgo) }
        val end = (start.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        return start.timeInMillis until end.timeInMillis
    }

    private fun weekRange(now: Calendar, weeksAgo: Int): LongRange {
        val start = startOfWeek(now).apply { add(Calendar.WEEK_OF_YEAR, -weeksAgo) }
        val end = (start.clone() as Calendar).apply { add(Calendar.WEEK_OF_YEAR, 1) }
        return start.timeInMillis until end.timeInMillis
    }

    private fun monthRange(now: Calendar, monthsAgo: Int): LongRange {
        val start = startOfMonth(now).apply { add(Calendar.MONTH, -monthsAgo) }
        val end = (start.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
        return start.timeInMillis until end.timeInMillis
    }

    private fun startOfDay(cal: Calendar): Calendar = (cal.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun startOfWeek(cal: Calendar): Calendar = startOfDay(cal).apply {
        set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
    }

    private fun startOfMonth(cal: Calendar): Calendar = startOfDay(cal).apply {
        set(Calendar.DAY_OF_MONTH, 1)
    }

    private companion object {
        val DAYS_AGO = Regex("""\b(\d{1,3})\s+days?\s+ago\b""")
        val LAST_WEEKDAY = Regex("""\blast\s+(mon(?:day)?|tue(?:s|sday)?|wed(?:nesday)?|thu(?:r|rs|rsday)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)\b""")
        const val MONTH_NAMES =
            "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|" +
                "sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
        val DAY_MONTH = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?($MONTH_NAMES)\b(?:,?\s+(\d{4}))?""")
        val MONTH_DAY = Regex("""\b($MONTH_NAMES)\.?\s+(\d{1,2})(?:st|nd|rd|th)?\b(?:,?\s+(\d{4}))?""")
        val DAY_MONTH_ANY = Regex(DAY_MONTH.pattern, RegexOption.IGNORE_CASE)
        val MONTH_DAY_ANY = Regex(MONTH_DAY.pattern, RegexOption.IGNORE_CASE)
        val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
            .withIndex().associate { (i, m) -> m to i }
        val WEEKDAYS = mapOf(
            "sun" to Calendar.SUNDAY, "mon" to Calendar.MONDAY, "tue" to Calendar.TUESDAY,
            "wed" to Calendar.WEDNESDAY, "thu" to Calendar.THURSDAY, "fri" to Calendar.FRIDAY,
            "sat" to Calendar.SATURDAY,
        )
    }
}
