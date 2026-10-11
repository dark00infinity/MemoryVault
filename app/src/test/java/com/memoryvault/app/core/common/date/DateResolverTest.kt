package com.memoryvault.app.core.common.date

import com.memoryvault.app.testing.TestDates
import com.memoryvault.app.testing.TestDates.at
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class DateResolverTest {

    private val resolver = TestDates.resolver(Locale.US)
    private lateinit var originalZone: TimeZone

    @Before
    fun saveZone() {
        originalZone = TimeZone.getDefault()
    }

    @After
    fun restoreZone() {
        TimeZone.setDefault(originalZone)
    }

    private fun ymd(millis: Long): Triple<Int, Int, Int> {
        val c = Calendar.getInstance().apply { timeInMillis = millis }
        return Triple(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
    }

    private fun hours(range: LongRange): Double = (range.last + 1 - range.first) / 3_600_000.0

    private fun day(question: String, now: Long) = resolver.resolve(question, now)!!.range

    // ---- relative phrases ----

    @Test
    fun `today and yesterday are consecutive whole days`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        val today = day("what did I save today", now)
        val yesterday = day("what did I save yesterday", now)
        assertEquals(today.first, yesterday.last + 1)
        assertEquals(24.0, hours(today), 0.0)
        assertTrue(now in today)
        assertTrue(now !in yesterday)
    }

    @Test
    fun `the possessive form of a phrase still matches`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        assertEquals(day("yesterday", now), day("summarise yesterday's uploaded bill", now))
    }

    @Test
    fun `the words used by the phrase are reported`() {
        val mention = resolver.resolve("summarise yesterday's uploaded bill", at(2026, Calendar.OCTOBER, 11))!!
        assertEquals(1, mention.firstWord)
        assertEquals(1, mention.lastWord)
        val longer = resolver.resolve("show me the day before yesterday please", at(2026, Calendar.OCTOBER, 11))!!
        assertEquals(3, longer.firstWord)
        assertEquals(5, longer.lastWord)
    }

    @Test
    fun `the longest matching phrase wins`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        assertEquals(day("2 days ago", now).first, day("the day before yesterday", now).first)
    }

    @Test
    fun `last week precedes this week and a month precedes a month`() {
        val now = at(2026, Calendar.SEPTEMBER, 16)
        assertEquals(day("this week", now).first, day("last week", now).last + 1)
        assertEquals(day("this month", now).first, day("last month", now).last + 1)
        assertTrue(now in day("this week", now))
    }

    @Test
    fun `n days ago`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        assertEquals(Triple(2026, Calendar.OCTOBER, 8), ymd(day("3 days ago", now).first))
        assertEquals(Triple(2026, Calendar.SEPTEMBER, 11), ymd(day("receipt from 30 days ago", now).first))
    }

    @Test
    fun `last weekday is never today`() {
        val friday = at(2026, Calendar.OCTOBER, 9)
        assertEquals(Triple(2026, Calendar.OCTOBER, 2), ymd(day("last friday", friday)))
        val wednesday = at(2026, Calendar.SEPTEMBER, 16)
        assertEquals(Triple(2026, Calendar.SEPTEMBER, 11), ymd(day("last friday", wednesday).first))
        assertEquals(Triple(2026, Calendar.SEPTEMBER, 9), ymd(day("last wednesday", wednesday).first))
    }

    private fun ymd(range: LongRange) = ymd(range.first)

    @Test
    fun `last month in january is december of the previous year`() {
        val range = day("last month", at(2027, Calendar.JANUARY, 15))
        assertEquals(Triple(2026, Calendar.DECEMBER, 1), ymd(range.first))
        assertEquals(Triple(2027, Calendar.JANUARY, 1), ymd(range.last + 1))
    }

    @Test
    fun `last year is the whole previous calendar year`() {
        val range = day("last year", at(2026, Calendar.OCTOBER, 11))
        assertEquals(Triple(2025, Calendar.JANUARY, 1), ymd(range.first))
        assertEquals(Triple(2026, Calendar.JANUARY, 1), ymd(range.last + 1))
    }

    @Test
    fun `yesterday on new years day is the last day of the old year`() {
        assertEquals(Triple(2026, Calendar.DECEMBER, 31), ymd(day("yesterday", at(2027, Calendar.JANUARY, 1, 0, 30))))
    }

    @Test
    fun `matching ignores case`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        assertEquals(day("yesterday", now), day("YESTERDAY", now))
        assertEquals(day("12 oct", now), day("12 OCT", now))
    }

    @Test
    fun `a question without a date gives null`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        for (q in listOf("", "   ", "hello", "who is Aman", "electricity bill amount", "4821 7733", "LV-5521", "1,284.50")) {
            assertNull(q, resolver.resolve(q, now))
        }
    }

    @Test
    fun `a relative phrase wins over an explicit day`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        assertEquals(day("yesterday", now), day("yesterday not 12 oct", now))
    }

    // ---- daylight saving and time zones ----

    @Test
    fun `a day with the clocks going back is 25 hours long`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        assertEquals(25.0, hours(day("yesterday", at(2026, Calendar.NOVEMBER, 2))), 0.0)
    }

    @Test
    fun `a day with the clocks going forward is 23 hours long`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        assertEquals(23.0, hours(day("yesterday", at(2026, Calendar.MARCH, 9))), 0.0)
    }

    @Test
    fun `an explicit day across a clock change spans that calendar day`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val range = day("1 nov 2026", at(2026, Calendar.DECEMBER, 1))
        assertEquals(25.0, hours(range), 0.0)
        assertEquals(Triple(2026, Calendar.NOVEMBER, 1), ymd(range))
    }

    @Test
    fun `today starts at local midnight in a half hour zone`() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        val range = day("today", at(2026, Calendar.OCTOBER, 11, 0, 30))
        val start = Calendar.getInstance().apply { timeInMillis = range.first }
        assertEquals(0, start.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, start.get(Calendar.MINUTE))
        assertEquals(11, start.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `just after midnight yesterday is the previous calendar day`() {
        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"))
        assertEquals(Triple(2026, Calendar.OCTOBER, 10), ymd(day("yesterday", at(2026, Calendar.OCTOBER, 11, 0, 5))))
    }

    // ---- explicit days ----

    @Test
    fun `explicit day without a year is the latest one not after now`() {
        // now is 16 Sep 2026, so 12 Oct has not happened yet this year
        assertEquals(Triple(2025, Calendar.OCTOBER, 12), ymd(day("uploaded on 12 oct", at(2026, Calendar.SEPTEMBER, 16))))
        assertEquals(Triple(2026, Calendar.SEPTEMBER, 5), ymd(day("bill from sep 5th", at(2026, Calendar.SEPTEMBER, 16))))
    }

    @Test
    fun `explicit day with a year and a long month name`() {
        assertEquals(Triple(2024, Calendar.DECEMBER, 31), ymd(day("files from 31 December 2024", at(2026, Calendar.JANUARY, 1))))
    }

    @Test
    fun `an explicit day spans exactly one day`() {
        assertEquals(24.0, hours(day("12 oct", at(2026, Calendar.OCTOBER, 20))), 0.0)
    }

    @Test
    fun `ordinal and punctuation variants all mean the same day`() {
        val now = at(2026, Calendar.OCTOBER, 20)
        val expected = day("12 oct", now)
        for (variant in listOf("12th oct", "oct 12", "Oct. 12th", "october 12", "12 Oct,", "12-oct", "oct 12, 2026")) {
            assertEquals(variant, expected, day(variant, now))
        }
    }

    @Test
    fun `december asked in january means the previous year`() {
        assertEquals(Triple(2026, Calendar.DECEMBER, 25), ymd(day("25 dec", at(2027, Calendar.JANUARY, 5))))
    }

    @Test
    fun `29 february needs a leap year`() {
        assertEquals(Triple(2028, Calendar.FEBRUARY, 29), ymd(day("receipt from 29 feb", at(2028, Calendar.MARCH, 1))))
        assertNull(resolver.resolve("receipt from 29 feb", at(2027, Calendar.MARCH, 1)))
        assertNull(resolver.resolve("29 feb 2027", at(2027, Calendar.MARCH, 1)))
    }

    @Test
    fun `words that merely contain a month name are not dates`() {
        val now = at(2026, Calendar.OCTOBER, 20)
        assertNull(resolver.resolve("2 decades of photos", now))
        assertNull(resolver.resolve("5 marching bands", now))
        assertNull(resolver.resolve("may I see my insurance", now))
        assertNull(resolver.resolve("the august company", now))
        assertNull(resolver.resolve("march 2026", now))
    }

    @Test
    fun `an impossible day is ignored`() {
        assertNull(resolver.resolve("31 feb", at(2026, Calendar.OCTOBER, 20)))
        assertNull(resolver.resolve("45 oct", at(2026, Calendar.OCTOBER, 20)))
        assertNull(resolver.resolve("0 oct", at(2026, Calendar.OCTOBER, 20)))
    }

    // ---- numeric dates follow the region's order ----

    @Test
    fun `numeric dates read month first for the US`() {
        val range = TestDates.resolver(Locale.US).resolve("saved 12/10/2026", at(2026, Calendar.DECEMBER, 20))!!.range
        assertEquals(Triple(2026, Calendar.DECEMBER, 10), ymd(range.first))
    }

    @Test
    fun `numeric dates read day first for the UK`() {
        val range = TestDates.resolver(Locale.UK).resolve("saved 12/10/2026", at(2026, Calendar.DECEMBER, 20))!!.range
        assertEquals(Triple(2026, Calendar.OCTOBER, 12), ymd(range.first))
    }

    @Test
    fun `numeric dates with dots as in German`() {
        val range = TestDates.resolver(Locale.GERMANY).resolve("am 12.10.2026 gespeichert", at(2026, Calendar.DECEMBER, 20))!!.range
        assertEquals(Triple(2026, Calendar.OCTOBER, 12), ymd(range.first))
    }

    @Test
    fun `iso dates work in every region`() {
        for (locale in listOf(Locale.US, Locale.UK, Locale.GERMANY, Locale.JAPAN)) {
            val range = TestDates.resolver(locale).resolve("saved 2026-10-12", at(2026, Calendar.DECEMBER, 20))!!.range
            assertEquals(locale.toString(), Triple(2026, Calendar.OCTOBER, 12), ymd(range.first))
        }
    }

    @Test
    fun `an impossible numeric date is ignored`() {
        assertNull(TestDates.resolver(Locale.UK).resolve("31/02/2026", at(2026, Calendar.DECEMBER, 20)))
        assertNull(TestDates.resolver(Locale.UK).resolve("99/99/2026", at(2026, Calendar.DECEMBER, 20)))
    }

    @Test
    fun `ordinary numbers are not dates`() {
        val now = at(2026, Calendar.DECEMBER, 20)
        for (text in listOf("Rs 1,284.50", "account 4821 7733", "version 1.2.3", "call 555-1234", "ref LV-5521")) {
            assertNull(text, TestDates.resolver(Locale.US).resolve(text, now))
        }
    }

    @Test
    fun `month names of another language work when that locale is configured`() {
        val french = TestDates.resolver(Locale.FRANCE, Locale.US)
        val range = french.resolve("enregistré le 12 octobre 2026", at(2026, Calendar.DECEMBER, 20))!!.range
        assertEquals(Triple(2026, Calendar.OCTOBER, 12), ymd(range.first))
    }

    @Test
    fun `hindi month names work when that locale is configured`() {
        val locale = Locale("hi", "IN")
        val october = java.time.Month.OCTOBER.getDisplayName(java.time.format.TextStyle.FULL, locale)
        val hindi = TestDates.resolver(locale, Locale.US)
        val range = hindi.resolve("12 $october 2026", at(2026, Calendar.DECEMBER, 20))!!.range
        assertEquals(Triple(2026, Calendar.OCTOBER, 12), ymd(range.first))
    }

    @Test
    fun `month names of a language that is not configured are not guessed`() {
        assertNull(TestDates.resolver(Locale.US).resolve("12 octobre 2026", at(2026, Calendar.DECEMBER, 20)))
    }

    // ---- finding every date in a document ----

    @Test
    fun `several dates are found in order with their offsets`() {
        val text = "Issued 1 Oct 2026. Due 12 Oct 2026. Late fee after 20 Oct 2026."
        val dates = resolver.findExplicitDates(text, at(2026, Calendar.OCTOBER, 11))
        assertEquals(3, dates.size)
        assertEquals("1 Oct 2026", text.substring(dates[0].start, dates[0].end))
        assertEquals("12 Oct 2026", text.substring(dates[1].start, dates[1].end))
        assertEquals("20 Oct 2026", text.substring(dates[2].start, dates[2].end))
    }

    @Test
    fun `a date without a year in a document uses the nearest occurrence`() {
        val dates = resolver.findExplicitDates("renews 2 January", at(2026, Calendar.DECEMBER, 31))
        assertEquals(Triple(2027, Calendar.JANUARY, 2), ymd(dates.single().dayStartMillis))
        val past = resolver.findExplicitDates("paid 30 December", at(2027, Calendar.JANUARY, 2))
        assertEquals(Triple(2026, Calendar.DECEMBER, 30), ymd(past.single().dayStartMillis))
    }

    @Test
    fun `a text with no dates gives none`() {
        assertTrue(resolver.findExplicitDates("Account number: 4821 7733. Amount due: Rs 1,284.50").isEmpty())
        assertTrue(resolver.findExplicitDates("").isEmpty())
    }

    @Test
    fun `a large document is scanned quickly`() {
        val text = "Payment received on 3 Sep 2026 for invoice 1234, amount 1,284.50.\n".repeat(20_000)
        val start = System.nanoTime()
        val dates = resolver.findExplicitDates(text, at(2026, Calendar.OCTOBER, 11))
        assertEquals(20_000, dates.size)
        assertTrue("took too long", (System.nanoTime() - start) / 1_000_000 < 8_000)
    }

    @Test
    fun `a huge question is handled in reasonable time`() {
        val q = "word ".repeat(40_000) + "yesterday"
        val start = System.nanoTime()
        assertNotNull(resolver.resolve(q, at(2026, Calendar.OCTOBER, 11)))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 4_000)
    }
}
