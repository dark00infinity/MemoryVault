package com.memoryvault.app.core.common.util

import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Recognizes relative-date phrases in a search query ("last week", "yesterday", ...)
 * and turns them into an epoch-millis range, for soft-boosting recency-relevant
 * results in retrieval. No Android dependencies so it's plain-JVM testable.
 */
@Singleton
class RelativeDateParser @Inject constructor() {

    fun parse(query: String, nowMillis: Long = System.currentTimeMillis()): LongRange? {
        val lower = query.lowercase()
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }

        return when {
            "yesterday" in lower -> dayRange(now, daysAgo = 1)
            "today" in lower -> dayRange(now, daysAgo = 0)
            "last week" in lower -> weekRange(now, weeksAgo = 1)
            "this week" in lower -> weekRange(now, weeksAgo = 0)
            "last month" in lower -> monthRange(now, monthsAgo = 1)
            "this month" in lower -> monthRange(now, monthsAgo = 0)
            else -> null
        }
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
}
