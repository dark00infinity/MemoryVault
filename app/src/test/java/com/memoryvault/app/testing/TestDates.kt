package com.memoryvault.app.testing

import com.memoryvault.app.core.common.date.CalendarUnit
import com.memoryvault.app.core.common.date.DateAnnotator
import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.date.RelativeDateLabeler
import com.memoryvault.app.core.common.date.RelativeDateVocabulary
import com.memoryvault.app.core.common.date.RelativePhrase
import com.memoryvault.app.core.common.date.RelativeSpec
import com.memoryvault.app.ml.rag.PromptBuilder
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/**
 * English phrases written out as test data so date logic can be tested on a plain JVM.
 * The app itself never uses a list like this: it reads the phrases from ICU
 * (see IcuRelativeDates, which has its own tests).
 */
class FakeRelativeDates : RelativeDateVocabulary, RelativeDateLabeler {

    override val phrases: List<RelativePhrase> = buildList {
        add(RelativePhrase(listOf("today"), RelativeSpec.Offset(CalendarUnit.DAY, 0)))
        add(RelativePhrase(listOf("yesterday"), RelativeSpec.Offset(CalendarUnit.DAY, -1)))
        add(RelativePhrase(listOf("day", "before", "yesterday"), RelativeSpec.Offset(CalendarUnit.DAY, -2)))
        add(RelativePhrase(listOf("this", "week"), RelativeSpec.Offset(CalendarUnit.WEEK, 0)))
        add(RelativePhrase(listOf("last", "week"), RelativeSpec.Offset(CalendarUnit.WEEK, -1)))
        add(RelativePhrase(listOf("this", "month"), RelativeSpec.Offset(CalendarUnit.MONTH, 0)))
        add(RelativePhrase(listOf("last", "month"), RelativeSpec.Offset(CalendarUnit.MONTH, -1)))
        add(RelativePhrase(listOf("last", "year"), RelativeSpec.Offset(CalendarUnit.YEAR, -1)))
        add(RelativePhrase(listOf("last", "friday"), RelativeSpec.LastWeekday(Calendar.FRIDAY)))
        add(RelativePhrase(listOf("last", "wednesday"), RelativeSpec.LastWeekday(Calendar.WEDNESDAY)))
        add(RelativePhrase(listOf("", "days", "ago"), RelativeSpec.Counted(CalendarUnit.DAY), countSlot = 0))
        add(RelativePhrase(listOf("", "weeks", "ago"), RelativeSpec.Counted(CalendarUnit.WEEK), countSlot = 0))
        add(RelativePhrase(listOf("", "months", "ago"), RelativeSpec.Counted(CalendarUnit.MONTH), countSlot = 0))
    }

    override fun label(daysFromToday: Long): String = when {
        daysFromToday == 0L -> "today"
        daysFromToday == 1L -> "tomorrow"
        daysFromToday == -1L -> "yesterday"
        daysFromToday > 1 -> "in $daysFromToday days"
        else -> "${abs(daysFromToday)} days ago"
    }
}

object TestDates {
    val fake = FakeRelativeDates()

    fun resolver(vararg locales: Locale = arrayOf(Locale.US)): DateResolver =
        DateResolver(fake, locales.toList())

    fun annotator(vararg locales: Locale = arrayOf(Locale.US)): DateAnnotator =
        DateAnnotator(resolver(*locales), fake)

    fun promptBuilder(): PromptBuilder = PromptBuilder(annotator())

    /** Local time on the given date; months are Calendar constants. */
    fun at(year: Int, month: Int, day: Int, hour: Int = 10, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month, day, hour, minute, 0)
        }.timeInMillis
}
