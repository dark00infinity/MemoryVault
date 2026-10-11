package com.memoryvault.app.core.common.date

import android.icu.text.DisplayContext
import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.AbsoluteUnit
import android.icu.text.RelativeDateTimeFormatter.Direction
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit
import android.icu.util.ULocale
import com.memoryvault.app.core.common.text.WordTokenizer
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

enum class CalendarUnit { DAY, WEEK, MONTH, YEAR }

/** What a relative phrase such as "yesterday" or "last friday" refers to. */
sealed interface RelativeSpec {
    /** The day, week, month or year [amount] units from now (negative is the past). */
    data class Offset(val unit: CalendarUnit, val amount: Int) : RelativeSpec

    /** The most recent given weekday before today, a [Calendar] constant such as Calendar.FRIDAY. */
    data class LastWeekday(val dayOfWeek: Int) : RelativeSpec
}

data class RelativePhrase(val words: List<String>, val spec: RelativeSpec)

/** The relative date phrases a language uses, as lists of lower-case words. */
interface RelativeDateVocabulary {
    val phrases: List<RelativePhrase>
}

/** Describes how far a day is from today, for example "tomorrow" or "3 days ago". */
interface RelativeDateLabeler {
    fun label(daysFromToday: Long): String
}

/**
 * Both interfaces backed by the system's ICU data, so the phrases come from locale data
 * (CLDR) instead of a hand-written English list: on a French phone "hier" and "il y a 3 jours"
 * work with no extra code. Phrases are produced for every locale in [locales].
 * Labels are produced in [labelLocale], the language the model prompt is written in.
 */
class IcuRelativeDates(
    private val locales: List<Locale>,
    private val labelLocale: Locale = Locale.ENGLISH,
) : RelativeDateVocabulary, RelativeDateLabeler {

    override val phrases: List<RelativePhrase> by lazy { buildPhrases() }

    private val labelFormatter: RelativeDateTimeFormatter by lazy { formatter(labelLocale) }

    override fun label(daysFromToday: Long): String {
        val formatter = labelFormatter
        return when {
            daysFromToday == 0L -> formatter.format(Direction.THIS, AbsoluteUnit.DAY)
            daysFromToday == 1L -> formatter.format(Direction.NEXT, AbsoluteUnit.DAY)
            daysFromToday == -1L -> formatter.format(Direction.LAST, AbsoluteUnit.DAY)
            else -> formatter.format(
                abs(daysFromToday).toDouble(),
                if (daysFromToday > 0) Direction.NEXT else Direction.LAST,
                RelativeUnit.DAYS,
            )
        } ?: daysFromToday.toString()
    }

    private fun formatter(locale: Locale): RelativeDateTimeFormatter =
        RelativeDateTimeFormatter.getInstance(
            ULocale.forLocale(locale),
            null,
            RelativeDateTimeFormatter.Style.LONG,
            DisplayContext.CAPITALIZATION_NONE,
        )

    private fun buildPhrases(): List<RelativePhrase> {
        val result = LinkedHashMap<List<String>, RelativeSpec>()
        for (locale in locales.distinct()) {
            val f = formatter(locale)
            fun add(text: String?, spec: RelativeSpec) {
                if (text.isNullOrBlank()) return
                val words = WordTokenizer.words(text, locale).map { it.text }
                if (words.isNotEmpty()) result.putIfAbsent(words, spec)
            }

            // Only the present and the past: the app searches what was saved, never the future.
            add(f.format(Direction.LAST_2, AbsoluteUnit.DAY), RelativeSpec.Offset(CalendarUnit.DAY, -2))
            add(f.format(Direction.LAST, AbsoluteUnit.DAY), RelativeSpec.Offset(CalendarUnit.DAY, -1))
            add(f.format(Direction.THIS, AbsoluteUnit.DAY), RelativeSpec.Offset(CalendarUnit.DAY, 0))
            for ((absolute, unit) in listOf(
                AbsoluteUnit.WEEK to CalendarUnit.WEEK,
                AbsoluteUnit.MONTH to CalendarUnit.MONTH,
                AbsoluteUnit.YEAR to CalendarUnit.YEAR,
            )) {
                add(f.format(Direction.LAST, absolute), RelativeSpec.Offset(unit, -1))
                add(f.format(Direction.THIS, absolute), RelativeSpec.Offset(unit, 0))
            }
            for ((absolute, dayOfWeek) in WEEKDAYS) {
                add(f.format(Direction.LAST, absolute), RelativeSpec.LastWeekday(dayOfWeek))
            }
            for ((relative, unit, max) in COUNTED_UNITS) {
                for (n in 1..max) {
                    add(f.format(n.toDouble(), Direction.LAST, relative), RelativeSpec.Offset(unit, -n))
                }
            }
        }
        return result.map { (words, spec) -> RelativePhrase(words, spec) }
    }

    private data class Counted(val relative: RelativeUnit, val unit: CalendarUnit, val max: Int)

    private companion object {
        val WEEKDAYS = listOf(
            AbsoluteUnit.SUNDAY to Calendar.SUNDAY,
            AbsoluteUnit.MONDAY to Calendar.MONDAY,
            AbsoluteUnit.TUESDAY to Calendar.TUESDAY,
            AbsoluteUnit.WEDNESDAY to Calendar.WEDNESDAY,
            AbsoluteUnit.THURSDAY to Calendar.THURSDAY,
            AbsoluteUnit.FRIDAY to Calendar.FRIDAY,
            AbsoluteUnit.SATURDAY to Calendar.SATURDAY,
        )

        // "3 days ago" up to about a month, "6 weeks ago", "5 months ago", "2 years ago".
        val COUNTED_UNITS = listOf(
            Counted(RelativeUnit.DAYS, CalendarUnit.DAY, 31),
            Counted(RelativeUnit.WEEKS, CalendarUnit.WEEK, 8),
            Counted(RelativeUnit.MONTHS, CalendarUnit.MONTH, 24),
            Counted(RelativeUnit.YEARS, CalendarUnit.YEAR, 5),
        )
    }
}
