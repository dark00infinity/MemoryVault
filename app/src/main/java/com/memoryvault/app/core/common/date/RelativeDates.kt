package com.memoryvault.app.core.common.date

import android.icu.text.DisplayContext
import android.icu.text.PluralRules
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
    /** The day, week, month or year [amount] units from now (negative is the past, positive the future). */
    data class Offset(val unit: CalendarUnit, val amount: Int) : RelativeSpec

    /** The most recent given weekday before today, a [Calendar] constant such as Calendar.FRIDAY. */
    data class LastWeekday(val dayOfWeek: Int) : RelativeSpec

    /** The nearest given weekday after today ("next friday"), a [Calendar] constant such as Calendar.FRIDAY. */
    data class NextWeekday(val dayOfWeek: Int) : RelativeSpec

    /** "N units ago" ([future] false) or "in N units" ([future] true) with N taken from the question; only the unit is known up front. */
    data class Counted(val unit: CalendarUnit, val future: Boolean = false) : RelativeSpec
}

/**
 * A relative phrase as lower-case words. For counted phrases ("3 days ago") [countSlot] is the
 * index of the word that holds the number, which matches any number; [spec] then gives the unit
 * and the number found in the question sets how far back.
 */
data class RelativePhrase(
    val words: List<String>,
    val spec: RelativeSpec,
    val countSlot: Int = NO_SLOT,
) {
    companion object {
        const val NO_SLOT = -1
    }
}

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
        val result = LinkedHashMap<Pair<List<String>, Int>, RelativeSpec>()
        for (locale in locales.distinct()) {
            val f = formatter(locale)
            fun add(text: String?, spec: RelativeSpec, countSlot: Int = RelativePhrase.NO_SLOT) {
                if (text.isNullOrBlank()) return
                val words = WordTokenizer.words(text, locale).map { it.text }.toMutableList()
                if (words.isEmpty()) return
                if (countSlot != RelativePhrase.NO_SLOT) words[countSlot] = ""
                result.putIfAbsent(words to countSlot, spec)
            }

            // The past and present say when something was saved; the future ("tomorrow", "next week") says
            // when something is due or happens, which is found in the items' own dates.
            // Where one word means both yesterday and tomorrow (Hindi, Bengali), the past reading is kept.
            add(f.format(Direction.LAST_2, AbsoluteUnit.DAY), RelativeSpec.Offset(CalendarUnit.DAY, -2))
            add(f.format(Direction.LAST, AbsoluteUnit.DAY), RelativeSpec.Offset(CalendarUnit.DAY, -1))
            add(f.format(Direction.THIS, AbsoluteUnit.DAY), RelativeSpec.Offset(CalendarUnit.DAY, 0))
            add(f.format(Direction.NEXT_2, AbsoluteUnit.DAY), RelativeSpec.Offset(CalendarUnit.DAY, 2))
            add(f.format(Direction.NEXT, AbsoluteUnit.DAY), RelativeSpec.Offset(CalendarUnit.DAY, 1))
            for ((absolute, unit) in listOf(
                AbsoluteUnit.WEEK to CalendarUnit.WEEK,
                AbsoluteUnit.MONTH to CalendarUnit.MONTH,
                AbsoluteUnit.YEAR to CalendarUnit.YEAR,
            )) {
                add(f.format(Direction.LAST, absolute), RelativeSpec.Offset(unit, -1))
                add(f.format(Direction.THIS, absolute), RelativeSpec.Offset(unit, 0))
                add(f.format(Direction.NEXT, absolute), RelativeSpec.Offset(unit, 1))
            }
            for ((absolute, dayOfWeek) in WEEKDAYS) {
                add(f.format(Direction.LAST, absolute), RelativeSpec.LastWeekday(dayOfWeek))
                add(f.format(Direction.NEXT, absolute), RelativeSpec.NextWeekday(dayOfWeek))
            }
            // "N units ago" for any N. Languages word the phrase differently for different counts
            // (one, two, few, many), so one example number per plural category of the language
            // gives every form, and the number itself is read from the question.
            val categories = PluralRules.forLocale(ULocale.forLocale(locale))
            for ((relative, unit) in COUNTED_UNITS) {
                for (keyword in categories.keywords) {
                    val example = categories.getSamples(keyword)
                        .firstOrNull { it >= 1.0 && it == Math.floor(it) && it < MAX_EXAMPLE } ?: continue
                    for (future in listOf(false, true)) {
                        val text = f.format(example, if (future) Direction.NEXT else Direction.LAST, relative) ?: continue
                        val slot = WordTokenizer.words(text, locale).indexOfFirst { word -> word.text.all(Character::isDigit) }
                        if (slot >= 0) {
                            add(text, RelativeSpec.Counted(unit, future), slot)
                        } else {
                            // Some languages spell the small counts out ("a day ago", "two days ago")
                            // instead of writing digits, so those are fixed phrases for that count.
                            add(text, RelativeSpec.Offset(unit, if (future) example.toInt() else -example.toInt()))
                        }
                    }
                }
            }
        }
        return result.map { (key, spec) -> RelativePhrase(key.first, spec, key.second) }
    }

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

        val COUNTED_UNITS = listOf(
            RelativeUnit.DAYS to CalendarUnit.DAY,
            RelativeUnit.WEEKS to CalendarUnit.WEEK,
            RelativeUnit.MONTHS to CalendarUnit.MONTH,
            RelativeUnit.YEARS to CalendarUnit.YEAR,
        )

        /** Example numbers for plural categories are taken below this, so they stay one or two digits. */
        const val MAX_EXAMPLE = 1000.0
    }
}
