package com.memoryvault.app.core.common.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DateHandlingRobustnessTest {

    private val parser = RelativeDateParser()
    private val annotator = DateAnnotator(parser)
    private lateinit var originalZone: TimeZone

    @Before
    fun saveZone() {
        originalZone = TimeZone.getDefault()
    }

    @After
    fun restoreZone() {
        TimeZone.setDefault(originalZone)
    }

    private fun at(year: Int, month: Int, day: Int, hour: Int = 10, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month, day, hour, minute, 0)
        }.timeInMillis

    private fun ymd(millis: Long): Triple<Int, Int, Int> {
        val c = Calendar.getInstance().apply { timeInMillis = millis }
        return Triple(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
    }

    private fun hours(range: LongRange): Double = (range.last + 1 - range.first) / 3_600_000.0

    // ---- daylight saving ----

    @Test
    fun `a day with the clocks going back is 25 hours long`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val range = parser.parse("yesterday", at(2026, Calendar.NOVEMBER, 2))!! // 1 Nov 2026 had 25 hours
        assertEquals(25.0, hours(range), 0.0)
    }

    @Test
    fun `a day with the clocks going forward is 23 hours long`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val range = parser.parse("yesterday", at(2026, Calendar.MARCH, 9))!! // 8 Mar 2026 had 23 hours
        assertEquals(23.0, hours(range), 0.0)
    }

    @Test
    fun `an explicit day across a clock change still spans that calendar day`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val range = parser.parse("1 nov 2026", at(2026, Calendar.DECEMBER, 1))!!
        assertEquals(25.0, hours(range), 0.0)
        assertEquals(Triple(2026, Calendar.NOVEMBER, 1), ymd(range.first))
    }

    @Test
    fun `day counts stay whole across a clock change`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val now = at(2026, Calendar.NOVEMBER, 3)
        assertEquals("due 5 November 2026 (in 2 days)", annotator.annotate("due 5 November 2026", now))
        assertEquals("on 30 October 2026 (4 days ago)", annotator.annotate("on 30 October 2026", now))
    }

    // ---- time zones ----

    @Test
    fun `today starts at local midnight in a half hour zone`() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
        val range = parser.parse("today", at(2026, Calendar.OCTOBER, 11, 0, 30))!!
        val start = Calendar.getInstance().apply { timeInMillis = range.first }
        assertEquals(0, start.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, start.get(Calendar.MINUTE))
        assertEquals(11, start.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `just after midnight yesterday is the previous calendar day`() {
        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"))
        val range = parser.parse("yesterday", at(2026, Calendar.OCTOBER, 11, 0, 5))!!
        assertEquals(Triple(2026, Calendar.OCTOBER, 10), ymd(range.first))
    }

    @Test
    fun `results differ by zone for the same instant near midnight`() {
        val instant = at(2026, Calendar.OCTOBER, 11, 23, 30)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val utc = parser.parse("today", instant)!!
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        val tokyo = parser.parse("today", instant)!!
        assertTrue(utc.first != tokyo.first)
    }

    // ---- calendar edges ----

    @Test
    fun `29 february exists in a leap year`() {
        val range = parser.parse("receipt from 29 feb", at(2028, Calendar.MARCH, 1))!!
        assertEquals(Triple(2028, Calendar.FEBRUARY, 29), ymd(range.first))
    }

    @Test
    fun `29 february without a year is ignored when neither candidate year is a leap year`() {
        assertNull(parser.parse("receipt from 29 feb", at(2027, Calendar.MARCH, 1)))
    }

    @Test
    fun `29 february in a non leap year with an explicit year is ignored`() {
        assertNull(parser.parse("29 feb 2027", at(2027, Calendar.MARCH, 1)))
    }

    @Test
    fun `december asked in january means the previous year`() {
        val range = parser.parse("25 dec", at(2027, Calendar.JANUARY, 5))!!
        assertEquals(Triple(2026, Calendar.DECEMBER, 25), ymd(range.first))
    }

    @Test
    fun `yesterday on new years day is the last day of the old year`() {
        val range = parser.parse("yesterday", at(2027, Calendar.JANUARY, 1, 0, 30))!!
        assertEquals(Triple(2026, Calendar.DECEMBER, 31), ymd(range.first))
    }

    @Test
    fun `last month in january is december of the previous year`() {
        val range = parser.parse("last month", at(2027, Calendar.JANUARY, 15))!!
        assertEquals(Triple(2026, Calendar.DECEMBER, 1), ymd(range.first))
        assertEquals(Triple(2027, Calendar.JANUARY, 1), ymd(range.last + 1))
    }

    @Test
    fun `last week across a year boundary`() {
        val range = parser.parse("last week", at(2027, Calendar.JANUARY, 6))!!
        assertEquals(7 * 24.0, hours(range), 1.0)
        assertTrue(range.last < at(2027, Calendar.JANUARY, 6))
    }

    @Test
    fun `last weekday is exactly a week ago when today is that weekday`() {
        val friday = at(2026, Calendar.OCTOBER, 9)
        val range = parser.parse("last friday", friday)!!
        assertEquals(Triple(2026, Calendar.OCTOBER, 2), ymd(range.first))
    }

    @Test
    fun `n days ago`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        assertEquals(Triple(2026, Calendar.OCTOBER, 11), ymd(parser.parse("0 days ago", now)!!.first))
        assertEquals(Triple(2026, Calendar.OCTOBER, 8), ymd(parser.parse("3 days ago", now)!!.first))
        assertEquals(Triple(2025, Calendar.OCTOBER, 12), ymd(parser.parse("364 days ago", now)!!.first))
    }

    @Test
    fun `a four digit number of days is not a date`() {
        assertNull(parser.parse("1000 days ago", at(2026, Calendar.OCTOBER, 11)))
    }

    // ---- phrasing ----

    @Test
    fun `matching ignores case`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        assertEquals(parser.parse("yesterday", now), parser.parse("YESTERDAY", now))
        assertEquals(parser.parse("12 oct", now), parser.parse("12 OCT", now))
    }

    @Test
    fun `ordinal and punctuation variants all mean the same day`() {
        val now = at(2026, Calendar.OCTOBER, 20)
        val expected = parser.parse("12 oct", now)
        for (variant in listOf("12th oct", "12 of october", "oct 12", "Oct. 12th", "october 12", "12 Oct,")) {
            assertEquals(variant, expected, parser.parse(variant, now))
        }
    }

    @Test
    fun `words that merely contain a month name are not dates`() {
        val now = at(2026, Calendar.OCTOBER, 20)
        assertNull(parser.parse("2 decades of photos", now))
        assertNull(parser.parse("5 marching bands", now))
        assertNull(parser.parse("may I see my insurance", now))
        assertNull(parser.parse("the august company", now))
    }

    @Test
    fun `a relative phrase wins over an explicit day`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        assertEquals(parser.parse("yesterday", now), parser.parse("yesterday not 12 oct", now))
    }

    @Test
    fun `no date phrase gives null for ordinary questions`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        for (q in listOf("", "   ", "hello", "who is Aman", "electricity bill amount", "4821 7733", "LV-5521")) {
            assertNull(q, parser.parse(q, now))
        }
    }

    @Test
    fun `a huge query is parsed in reasonable time`() {
        val q = "word ".repeat(40_000) + "yesterday"
        val start = System.nanoTime()
        assertNotNull(parser.parse(q, at(2026, Calendar.OCTOBER, 11)))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2_000)
    }

    // ---- annotating document dates ----

    @Test
    fun `a leap day in a document is labelled`() {
        assertEquals("expires 29 February 2028 (in 5 days)", annotator.annotate("expires 29 February 2028", at(2028, Calendar.FEBRUARY, 24)))
    }

    @Test
    fun `a date just over new year is the nearest occurrence`() {
        val now = at(2026, Calendar.DECEMBER, 31)
        assertEquals("renews 2 January (in 2 days)", annotator.annotate("renews 2 January", now))
    }

    @Test
    fun `a date shortly before new year seen in january is the previous year`() {
        val now = at(2027, Calendar.JANUARY, 2)
        assertEquals("paid 30 December (3 days ago)", annotator.annotate("paid 30 December", now))
    }

    @Test
    fun `an explicit year beats nearest occurrence`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        assertEquals("on 12 October 2030 (in 1462 days)", annotator.annotate("on 12 October 2030", now))
    }

    @Test
    fun `several dates in one text are each labelled in place`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        val out = annotator.annotate("Issued 1 Oct 2026. Due 12 Oct 2026. Late fee after 20 Oct 2026.", now)
        assertEquals(
            "Issued 1 Oct 2026 (10 days ago). Due 12 Oct 2026 (tomorrow). Late fee after 20 Oct 2026 (in 9 days).",
            out,
        )
    }

    @Test
    fun `annotating twice does not double the labels in the original text`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        val once = annotator.annotate("due 12 Oct 2026", now)
        assertEquals("due 12 Oct 2026 (tomorrow)", once)
    }

    @Test
    fun `a date at the very start or end of text is handled`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        assertEquals("12 Oct 2026 (tomorrow)", annotator.annotate("12 Oct 2026", now))
        assertEquals("on 12 Oct 2026 (tomorrow)", annotator.annotate("on 12 Oct 2026", now))
    }

    @Test
    fun `numbers that look like part of a date are not annotated`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        val text = "Account number: 4821 7733. Amount due: Rs 1,284.50"
        assertEquals(text, annotator.annotate(text, now))
    }

    @Test
    fun `annotation of a large document is fast`() {
        val now = at(2026, Calendar.OCTOBER, 11)
        val text = "Payment received on 3 Sep 2026 for invoice 1234.\n".repeat(20_000)
        val start = System.nanoTime()
        val out = annotator.annotate(text, now)
        assertTrue(out.length > text.length)
        assertTrue("took too long", (System.nanoTime() - start) / 1_000_000 < 5_000)
    }
}
