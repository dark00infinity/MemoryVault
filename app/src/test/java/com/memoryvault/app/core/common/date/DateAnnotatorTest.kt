package com.memoryvault.app.core.common.date

import com.memoryvault.app.testing.TestDates
import com.memoryvault.app.testing.TestDates.at
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DateAnnotatorTest {

    private val annotator = TestDates.annotator()
    private val now = at(2026, Calendar.OCTOBER, 11, 9, 30) // a Sunday
    private lateinit var originalZone: TimeZone

    @Before
    fun saveZone() {
        originalZone = TimeZone.getDefault()
    }

    @After
    fun restoreZone() {
        TimeZone.setDefault(originalZone)
    }

    @Test
    fun `tomorrow today and yesterday are labelled`() {
        assertEquals("Due date: 12 October 2026 (tomorrow)", annotator.annotate("Due date: 12 October 2026", now))
        assertEquals("on 11 Oct 2026 (today)", annotator.annotate("on 11 Oct 2026", now))
        assertEquals("on 10 Oct 2026 (yesterday)", annotator.annotate("on 10 Oct 2026", now))
    }

    @Test
    fun `other distances are counted in days`() {
        assertEquals("paid 1 October 2026 (10 days ago)", annotator.annotate("paid 1 October 2026", now))
        assertEquals("due 30 November 2026 (in 50 days)", annotator.annotate("due 30 November 2026", now))
    }

    @Test
    fun `a date without a year uses the nearest occurrence`() {
        assertEquals("due on 30 November (in 50 days)", annotator.annotate("due on 30 November", now))
        assertEquals("check-in 3 November (in 23 days)", annotator.annotate("check-in 3 November", now))
        assertEquals("renews 2 January (in 2 days)", annotator.annotate("renews 2 January", at(2026, Calendar.DECEMBER, 31)))
        assertEquals("paid 30 December (3 days ago)", annotator.annotate("paid 30 December", at(2027, Calendar.JANUARY, 2)))
    }

    @Test
    fun `month first and several dates in one text`() {
        assertEquals(
            "from Oct 10 (yesterday) to Oct 12 (tomorrow)",
            annotator.annotate("from Oct 10 to Oct 12", now),
        )
        assertEquals(
            "Issued 1 Oct 2026 (10 days ago). Due 12 Oct 2026 (tomorrow). Late fee after 20 Oct 2026 (in 9 days).",
            annotator.annotate("Issued 1 Oct 2026. Due 12 Oct 2026. Late fee after 20 Oct 2026.", now),
        )
    }

    @Test
    fun `numeric dates are labelled`() {
        // The US reads month first, so this is 12 October; the UK reads it as 10 December.
        assertEquals("due 10/12/2026 (tomorrow)", annotator.annotate("due 10/12/2026", now))
        assertEquals("due 10/12/2026 (in 60 days)", TestDates.annotator(java.util.Locale.UK).annotate("due 10/12/2026", now))
        assertEquals("on 2026-10-12 (tomorrow)", annotator.annotate("on 2026-10-12", now))
    }

    @Test
    fun `text without dates is unchanged`() {
        val text = "Account number: 4821 7733. Amount due: Rs 1,284.50"
        assertEquals(text, annotator.annotate(text, now))
        assertEquals("", annotator.annotate("", now))
    }

    @Test
    fun `impossible dates are left alone`() {
        assertEquals("on 31 Feb", annotator.annotate("on 31 Feb", now))
    }

    @Test
    fun `an explicit year is respected`() {
        assertEquals("on 12 October 2030 (in 1462 days)", annotator.annotate("on 12 October 2030", now))
        assertEquals("expires 29 February 2028 (in 5 days)", annotator.annotate("expires 29 February 2028", at(2028, Calendar.FEBRUARY, 24)))
    }

    @Test
    fun `a date at the very start or end of the text is handled`() {
        assertEquals("12 Oct 2026 (tomorrow)", annotator.annotate("12 Oct 2026", now))
        assertEquals("on 12 Oct 2026 (tomorrow)", annotator.annotate("on 12 Oct 2026", now))
    }

    @Test
    fun `day counts stay whole across a clock change`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val evening = at(2026, Calendar.NOVEMBER, 3)
        assertEquals("due 5 November 2026 (in 2 days)", annotator.annotate("due 5 November 2026", evening))
        assertEquals("on 30 October 2026 (4 days ago)", annotator.annotate("on 30 October 2026", evening))
    }

    @Test
    fun `the original text is kept exactly apart from the labels`() {
        val text = "Line one\n  Due 12 Oct 2026!\n\tLine three"
        val out = annotator.annotate(text, now)
        assertEquals(text.replace("2026!", "2026 (tomorrow)!"), out)
    }

    @Test
    fun `a large document is annotated quickly`() {
        val text = "Payment received on 3 Sep 2026 for invoice 1234.\n".repeat(20_000)
        val start = System.nanoTime()
        val out = annotator.annotate(text, now)
        assertTrue(out.length > text.length)
        assertTrue("took too long", (System.nanoTime() - start) / 1_000_000 < 8_000)
    }
}
