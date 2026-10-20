package com.memoryvault.app.core.common.date

import com.memoryvault.app.testing.TestDates.at
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.Locale

/** The real ICU-backed vocabulary: phrases come from locale data, not from a list in the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IcuRelativeDatesTest {

    private fun resolver(vararg locales: Locale): DateResolver {
        val list = locales.toList()
        return DateResolver(IcuRelativeDates(list), list)
    }

    private fun dayOf(range: LongRange): Triple<Int, Int, Int> {
        val c = Calendar.getInstance().apply { timeInMillis = range.first }
        return Triple(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
    }

    private val now = at(2026, Calendar.OCTOBER, 11) // a Sunday

    @Test
    fun `english phrases come from ICU`() {
        val r = resolver(Locale.ENGLISH)
        assertEquals(Triple(2026, Calendar.OCTOBER, 10), dayOf(r.resolve("anything yesterday", now)!!.range))
        assertEquals(Triple(2026, Calendar.OCTOBER, 11), dayOf(r.resolve("what did I save today", now)!!.range))
        assertEquals(Triple(2026, Calendar.OCTOBER, 8), dayOf(r.resolve("3 days ago", now)!!.range))
        assertEquals(Triple(2026, Calendar.OCTOBER, 9), dayOf(r.resolve("last friday", now)!!.range))
    }

    @Test
    fun `weeks months and years`() {
        val r = resolver(Locale.ENGLISH)
        val thisWeek = r.resolve("this week", now)!!.range
        val lastWeek = r.resolve("last week", now)!!.range
        assertEquals(thisWeek.first, lastWeek.last + 1)
        assertEquals(Triple(2026, Calendar.SEPTEMBER, 1), dayOf(r.resolve("last month", now)!!.range))
        assertEquals(Triple(2025, Calendar.JANUARY, 1), dayOf(r.resolve("last year", now)!!.range))
        assertEquals(Triple(2026, Calendar.AUGUST, 1), dayOf(r.resolve("2 months ago", now)!!.range))
    }

    @Test
    fun `french phrases work on a french phone`() {
        val r = resolver(Locale.FRENCH)
        assertEquals(Triple(2026, Calendar.OCTOBER, 10), dayOf(r.resolve("la facture d'hier", now)!!.range))
        assertEquals(Triple(2026, Calendar.OCTOBER, 8), dayOf(r.resolve("il y a 3 jours", now)!!.range))
        assertEquals(Triple(2026, Calendar.OCTOBER, 9), dayOf(r.resolve("vendredi dernier", now)!!.range))
    }

    @Test
    fun `hindi phrases work on a hindi phone`() {
        val vocabulary = IcuRelativeDates(listOf(Locale("hi")))
        val yesterday = vocabulary.phrases.first { it.spec == RelativeSpec.Offset(CalendarUnit.DAY, -1) }
        val r = resolver(Locale("hi"))
        val question = "मेरा बिल " + yesterday.words.joinToString(" ")
        assertEquals(Triple(2026, Calendar.OCTOBER, 10), dayOf(r.resolve(question, now)!!.range))
    }

    @Test
    fun `english still works on a phone set to another language when english is added`() {
        val r = resolver(Locale.FRENCH, Locale.ENGLISH)
        assertEquals(Triple(2026, Calendar.OCTOBER, 10), dayOf(r.resolve("yesterday", now)!!.range))
        assertEquals(Triple(2026, Calendar.OCTOBER, 10), dayOf(r.resolve("hier", now)!!.range))
    }

    @Test
    fun `a language that is not configured is not guessed`() {
        assertNull(resolver(Locale.ENGLISH).resolve("hier", now))
    }

    @Test
    fun `future phrases give the days ahead`() {
        val r = resolver(Locale.ENGLISH)
        assertEquals(Triple(2026, Calendar.OCTOBER, 12), dayOf(r.resolve("what is due tomorrow", now)!!.range))
        assertEquals(Triple(2026, Calendar.OCTOBER, 14), dayOf(r.resolve("what is due in 3 days", now)!!.range))
        assertEquals(Triple(2026, Calendar.OCTOBER, 16), dayOf(r.resolve("my appointment next friday", now)!!.range))
    }

    @Test
    fun `next week and next month cover the whole period`() {
        val r = resolver(Locale.ENGLISH)
        val week = r.resolve("bills due next week", now)!!.range
        val first = Calendar.getInstance().apply { timeInMillis = week.first }
        val last = Calendar.getInstance().apply { timeInMillis = week.last }
        assertTrue(first.get(Calendar.DAY_OF_YEAR) != last.get(Calendar.DAY_OF_YEAR))
        assertTrue(week.first > now)
        val month = r.resolve("what renews next month", now)!!.range
        assertEquals(Triple(2026, Calendar.NOVEMBER, 1), dayOf(month))
    }

    @Test
    fun `in a number of weeks counts forward`() {
        val r = resolver(Locale.ENGLISH)
        val range = r.resolve("what is due in 2 weeks", now)!!.range
        assertTrue(range.first > now)
        // the second week from this one: it starts 14 days after the start of this week
        val days = (range.first - now) / (24 * 3600 * 1000)
        assertTrue("starts $days days from now", days in 8..14)
    }

    @Test
    fun `a question without a future phrase is not read as one`() {
        val r = resolver(Locale.ENGLISH)
        assertEquals(null, r.resolve("what is my next flight", now))
        assertEquals(null, r.resolve("which bill is next", now))
    }

    @Test
    fun `the vocabulary covers the past, the present and the future`() {
        val specs = IcuRelativeDates(listOf(Locale.ENGLISH)).phrases.map { it.spec }
        val offsets = specs.filterIsInstance<RelativeSpec.Offset>()
        assertTrue(offsets.any { it.amount < 0 })
        assertTrue(offsets.any { it.amount == 0 })
        assertTrue(offsets.any { it.amount > 0 })
        assertTrue(specs.filterIsInstance<RelativeSpec.NextWeekday>().isNotEmpty())
        assertTrue(specs.filterIsInstance<RelativeSpec.Counted>().any { it.future })
    }

    @Test
    fun `phrases are unique`() {
        val phrases = IcuRelativeDates(listOf(Locale.ENGLISH, Locale.FRENCH)).phrases
        assertEquals(phrases.size, phrases.map { it.words }.distinct().size)
    }

    @Test
    fun `labels are written in the prompt language`() {
        val labels = IcuRelativeDates(listOf(Locale.FRENCH), labelLocale = Locale.ENGLISH)
        assertEquals("today", labels.label(0))
        assertEquals("tomorrow", labels.label(1))
        assertEquals("yesterday", labels.label(-1))
        assertEquals("in 3 days", labels.label(3))
        assertEquals("10 days ago", labels.label(-10))
    }

    @Test
    fun `large day counts are labelled`() {
        val labels = IcuRelativeDates(listOf(Locale.ENGLISH))
        assertNotNull(labels.label(1462))
        assertEquals("1,462 days ago", labels.label(-1462))
    }

    @Test
    fun `the resolver and the annotator work together on real data`() {
        val dates = IcuRelativeDates(listOf(Locale.ENGLISH))
        val annotator = DateAnnotator(DateResolver(dates, listOf(Locale.ENGLISH)), dates)
        assertEquals("Due date: 12 October 2026 (tomorrow)", annotator.annotate("Due date: 12 October 2026", now))
    }
}
