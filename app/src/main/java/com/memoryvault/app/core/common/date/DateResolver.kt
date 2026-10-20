package com.memoryvault.app.core.common.date

import com.memoryvault.app.core.common.text.Word
import com.memoryvault.app.core.common.text.WordTokenizer
import java.text.ParsePosition
import java.time.DateTimeException
import java.time.LocalDate
import java.time.Month
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.time.format.ResolverStyle
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/**
 * Finds dates in text and turns them into time ranges, using locale data from the platform
 * (month names and numeric date order from java.time, relative phrases from ICU through
 * [RelativeDateVocabulary]) instead of hand-written patterns. Works in every language the
 * device has data for.
 */
class DateResolver(
    private val vocabulary: RelativeDateVocabulary,
    private val locales: List<Locale>,
) {

    /** A date phrase in a question: the time range it covers and which words it used. */
    data class Mention(val range: LongRange, val firstWord: Int, val lastWord: Int)

    /** An explicit calendar day in text: character offsets [start, end) and local midnight. */
    data class ExplicitDate(
        val start: Int,
        val end: Int,
        val firstWord: Int,
        val lastWord: Int,
        val dayStartMillis: Long,
    )

    enum class YearRule {
        /** Without a year, the latest such day that is not in the future (for "uploaded on 12 oct"). */
        LATEST_NOT_AFTER_NOW,

        /** Without a year, the occurrence closest to today in either direction (for dates in documents). */
        NEAREST,
    }

    /** The date phrase of [question], preferring a relative phrase ("yesterday") over an explicit day. */
    fun resolve(question: String, nowMillis: Long = System.currentTimeMillis()): Mention? {
        val words = WordTokenizer.words(question, locales.firstOrNull() ?: Locale.ROOT)
        return resolveRelative(words, nowMillis)
            ?: explicitDates(question, words, nowMillis, YearRule.LATEST_NOT_AFTER_NOW).firstOrNull()?.let {
                Mention(dayRange(it.dayStartMillis), it.firstWord, it.lastWord)
            }
    }

    /** Every explicit calendar day in [text] ("12 October 2026", "oct 12", "12/10/2026"). */
    fun findExplicitDates(
        text: String,
        nowMillis: Long = System.currentTimeMillis(),
        rule: YearRule = YearRule.NEAREST,
    ): List<ExplicitDate> {
        val words = WordTokenizer.words(text, locales.firstOrNull() ?: Locale.ROOT)
        return explicitDates(text, words, nowMillis, rule)
    }

    // ---- relative phrases ----

    private fun resolveRelative(words: List<Word>, nowMillis: Long): Mention? {
        var best: Mention? = null
        var bestLength = 0
        for (phrase in vocabulary.phrases) {
            val length = phrase.words.size
            if (length <= bestLength || length > words.size) continue
            val at = indexOfPhrase(words, phrase)
            if (at < 0) continue
            val spec = if (phrase.countSlot == RelativePhrase.NO_SLOT) {
                phrase.spec
            } else {
                val count = numberOf(words[at + phrase.countSlot].text) ?: continue
                val counted = phrase.spec as RelativeSpec.Counted
                RelativeSpec.Offset(counted.unit, if (counted.future) count else -count)
            }
            bestLength = length
            best = Mention(rangeFor(spec, nowMillis), at, at + length - 1)
        }
        return best
    }

    /** Start of the first place in [words] where [phrase] fits; a count slot fits any number. */
    private fun indexOfPhrase(words: List<Word>, phrase: RelativePhrase): Int {
        for (start in 0..words.size - phrase.words.size) {
            var matches = true
            for (offset in phrase.words.indices) {
                val word = words[start + offset].text
                val fits = if (offset == phrase.countSlot) numberOf(word) != null else word == phrase.words[offset]
                if (!fits) {
                    matches = false
                    break
                }
            }
            if (matches) return start
        }
        return -1
    }

    /** The whole number written in [word] in any script's digits ("3", "३", "٣"), or null. */
    private fun numberOf(word: String): Int? {
        if (word.isEmpty() || word.length > MAX_COUNT_DIGITS) return null
        var value = 0
        for (c in word) {
            val digit = Character.digit(c, 10)
            if (digit < 0) return null
            value = value * 10 + digit
        }
        return value.takeIf { it >= 1 }
    }

    private fun rangeFor(spec: RelativeSpec, nowMillis: Long): LongRange {
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        return when (spec) {
            is RelativeSpec.Offset -> when (spec.unit) {
                CalendarUnit.DAY -> span(startOfDay(now).apply { add(Calendar.DAY_OF_YEAR, spec.amount) }, Calendar.DAY_OF_YEAR)
                CalendarUnit.WEEK -> span(startOfWeek(now).apply { add(Calendar.WEEK_OF_YEAR, spec.amount) }, Calendar.WEEK_OF_YEAR)
                CalendarUnit.MONTH -> span(startOfMonth(now).apply { add(Calendar.MONTH, spec.amount) }, Calendar.MONTH)
                CalendarUnit.YEAR -> span(startOfYear(now).apply { add(Calendar.YEAR, spec.amount) }, Calendar.YEAR)
            }
            is RelativeSpec.Counted -> error("a counted phrase needs its number first")
            is RelativeSpec.NextWeekday -> {
                val daysAhead = ((spec.dayOfWeek - now.get(Calendar.DAY_OF_WEEK) + 6) % 7) + 1 // 1..7, never today
                span(startOfDay(now).apply { add(Calendar.DAY_OF_YEAR, daysAhead) }, Calendar.DAY_OF_YEAR)
            }
            is RelativeSpec.LastWeekday -> {
                val daysAgo = ((now.get(Calendar.DAY_OF_WEEK) - spec.dayOfWeek + 6) % 7) + 1 // 1..7, never today
                span(startOfDay(now).apply { add(Calendar.DAY_OF_YEAR, -daysAgo) }, Calendar.DAY_OF_YEAR)
            }
        }
    }

    private fun span(start: Calendar, field: Int): LongRange {
        val end = (start.clone() as Calendar).apply { add(field, 1) }
        return start.timeInMillis until end.timeInMillis
    }

    private fun dayRange(dayStartMillis: Long): LongRange {
        val start = Calendar.getInstance().apply { timeInMillis = dayStartMillis }
        return span(start, Calendar.DAY_OF_YEAR)
    }

    // ---- explicit days ----

    private val monthNames: Map<String, Int> by lazy {
        val names = HashMap<String, Int>()
        for (locale in locales.distinct()) {
            for (month in Month.values()) {
                for (style in MONTH_STYLES) {
                    val name = month.getDisplayName(style, locale).lowercase(Locale.ROOT).trimEnd('.')
                    if (name.isNotEmpty()) names.putIfAbsent(name, month.value)
                }
            }
        }
        names
    }

    /** Numeric day formats of each locale (day before month or the reverse) plus ISO year-month-day. */
    private val numericFormats: List<DateTimeFormatter> by lazy {
        val patterns = LinkedHashSet<Pair<String, Locale>>()
        patterns.add("u-M-d" to Locale.ROOT)
        for (locale in locales.distinct()) {
            val localized = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale,
            )
            patterns.add(strictYearPattern(localized) to locale)
        }
        patterns.map { (pattern, locale) ->
            DateTimeFormatter.ofPattern(pattern, locale).withResolverStyle(ResolverStyle.STRICT)
        }
    }

    /** Turns "dd/MM/yy" into "dd/MM/u": any number of year digits, and strict day checking. */
    private fun strictYearPattern(pattern: String): String {
        val out = StringBuilder()
        var previousWasYear = false
        for (c in pattern) {
            val isYear = c == 'y' || c == 'u'
            if (isYear) {
                if (!previousWasYear) out.append('u')
            } else {
                out.append(c)
            }
            previousWasYear = isYear
        }
        return out.toString()
    }

    private fun explicitDates(text: String, words: List<Word>, nowMillis: Long, rule: YearRule): List<ExplicitDate> {
        val found = ArrayList<ExplicitDate>()
        val used = BooleanArray(words.size)

        // Named months: "12 oct", "oct 12th", "12 October 2026".
        for (i in words.indices) {
            val month = monthNames[words[i].text] ?: continue
            val dayIndex = when {
                i > 0 && !used[i - 1] && isDay(words[i - 1]) && closeTogether(text, words[i - 1], words[i]) -> i - 1
                i + 1 < words.size && !used[i + 1] && isDay(words[i + 1]) && closeTogether(text, words[i], words[i + 1]) -> i + 1
                else -> continue
            }
            val first = minOf(i, dayIndex)
            var last = maxOf(i, dayIndex)
            var year: Int? = null
            if (last + 1 < words.size && isYear(words[last + 1]) && closeTogether(text, words[last], words[last + 1])) {
                year = words[last + 1].text.toInt()
                last++
            }
            val dayStart = resolveDay(month, dayNumber(words[dayIndex]), year, nowMillis, rule) ?: continue
            for (k in first..last) used[k] = true
            found.add(ExplicitDate(words[first].start, words[last].end, first, last, dayStart))
        }

        // Numeric days: "12/10/2026" read in the order the device's region uses, or "2026-10-12".
        for (i in words.indices) {
            if (used[i] || !words[i].text[0].isDigit()) continue
            // A numeric date has a separator right after its first number; checking that first
            // keeps ordinary numbers (prices, account numbers) from being tried as dates.
            if (!hasDateSeparatorAfterFirstNumber(text, words[i].start)) continue
            val parsed = parseNumericDate(text, words[i].start) ?: continue
            var last = i
            while (last + 1 < words.size && words[last + 1].start < parsed.first) last++
            if ((i..last).any { used[it] }) continue
            for (k in i..last) used[k] = true
            found.add(ExplicitDate(words[i].start, parsed.first, i, last, parsed.second))
        }
        return found.sortedBy { it.start }
    }

    /** End offset and local midnight of a numeric date starting at [start], or null. */
    private fun parseNumericDate(text: String, start: Int): Pair<Int, Long>? {
        for (format in numericFormats) {
            // Try the longest reading first so "12/10/2026" is not cut to "12/10/20".
            for (length in minOf(MAX_NUMERIC_DATE, text.length - start) downTo MIN_NUMERIC_DATE) {
                val position = ParsePosition(0)
                val date = try {
                    LocalDate.from(format.parse(text.substring(start, start + length), position))
                } catch (e: DateTimeException) {
                    continue
                }
                if (position.index == 0) continue
                // Two-digit years are too ambiguous ("1.2.3" is a version number, not a date).
                if (date.year < MIN_YEAR) continue
                return (start + position.index) to toMillis(date)
            }
        }
        return null
    }

    private fun hasDateSeparatorAfterFirstNumber(text: String, start: Int): Boolean {
        var i = start
        while (i < text.length && text[i].isDigit()) i++
        return i < text.length && text[i] in NUMERIC_SEPARATORS
    }

    private fun resolveDay(month: Int, day: Int, year: Int?, nowMillis: Long, rule: YearRule): Long? {
        if (year != null) return dateOrNull(year, month, day)?.let(::toMillis)
        val thisYear = Calendar.getInstance().apply { timeInMillis = nowMillis }.get(Calendar.YEAR)
        val candidates = listOf(thisYear - 1, thisYear, thisYear + 1).mapNotNull { y ->
            dateOrNull(y, month, day)?.let(::toMillis)
        }
        return when (rule) {
            YearRule.LATEST_NOT_AFTER_NOW -> candidates.filter { it <= nowMillis }.maxOrNull()
            YearRule.NEAREST -> candidates.minByOrNull { abs(it - nowMillis) }
        }
    }

    private fun dateOrNull(year: Int, month: Int, day: Int): LocalDate? =
        try {
            LocalDate.of(year, month, day)
        } catch (e: DateTimeException) {
            null
        }

    private fun toMillis(date: LocalDate): Long =
        Calendar.getInstance().apply {
            clear()
            set(date.year, date.monthValue - 1, date.dayOfMonth, 0, 0, 0)
        }.timeInMillis

    // ---- word helpers ----

    /** "12", "12th" or "1er": one or two digits, optionally followed by a short ordinal ending. */
    private fun dayNumber(word: Word): Int {
        val digits = word.text.takeWhile { it.isDigit() }
        val ending = word.text.length - digits.length
        if (digits.isEmpty() || digits.length > 2 || ending > MAX_ORDINAL_ENDING) return -1
        if (word.text.drop(digits.length).any { it.isDigit() }) return -1
        return digits.toInt()
    }

    private fun isDay(word: Word): Boolean = dayNumber(word) in 1..31

    private fun isYear(word: Word): Boolean =
        word.text.length == 4 && word.text.all { it.isDigit() } && word.text.toInt() in MIN_YEAR..MAX_YEAR

    /** True when only spaces and light punctuation separate the two words. */
    private fun closeTogether(text: String, left: Word, right: Word): Boolean {
        if (right.start < left.end) return false
        for (i in left.end until right.start) {
            val c = text[i]
            if (!(c.isWhitespace() || c == ',' || c == '.' || c == '-')) return false
        }
        return true
    }

    // ---- calendar helpers ----

    private fun startOfDay(cal: Calendar): Calendar = (cal.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun startOfWeek(cal: Calendar): Calendar = startOfDay(cal).apply { set(Calendar.DAY_OF_WEEK, firstDayOfWeek) }

    private fun startOfMonth(cal: Calendar): Calendar = startOfDay(cal).apply { set(Calendar.DAY_OF_MONTH, 1) }

    private fun startOfYear(cal: Calendar): Calendar = startOfDay(cal).apply { set(Calendar.DAY_OF_YEAR, 1) }

    private companion object {
        val MONTH_STYLES = listOf(TextStyle.FULL, TextStyle.SHORT, TextStyle.FULL_STANDALONE, TextStyle.SHORT_STANDALONE)
        const val MAX_ORDINAL_ENDING = 3
        const val MAX_COUNT_DIGITS = 4
        const val MIN_YEAR = 1900
        const val MAX_YEAR = 2200
        const val MIN_NUMERIC_DATE = 6
        val NUMERIC_SEPARATORS = setOf('/', '.', '-')
        const val MAX_NUMERIC_DATE = 10
    }
}
