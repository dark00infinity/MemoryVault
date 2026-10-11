package com.memoryvault.app.core.common.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class DateAnnotatorTest {

    private val annotator = DateAnnotator()

    // Sunday 11 October 2026, mid-morning
    private val now = Calendar.getInstance().apply {
        set(2026, Calendar.OCTOBER, 11, 9, 30, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun `tomorrow is labelled`() {
        assertEquals("Due date: 12 October 2026 (tomorrow)", annotator.annotate("Due date: 12 October 2026", now))
    }

    @Test
    fun `today and yesterday are labelled`() {
        assertEquals("on 11 Oct 2026 (today)", annotator.annotate("on 11 Oct 2026", now))
        assertEquals("on 10 Oct 2026 (yesterday)", annotator.annotate("on 10 Oct 2026", now))
    }

    @Test
    fun `past and future distances are counted in days`() {
        assertEquals("paid 1 October 2026 (10 days ago)", annotator.annotate("paid 1 October 2026", now))
        assertEquals("due 30 November 2026 (in 50 days)", annotator.annotate("due 30 November 2026", now))
    }

    @Test
    fun `date without a year uses the nearest occurrence`() {
        assertEquals("due on 30 November (in 50 days)", annotator.annotate("due on 30 November", now))
        // 20 Dec is nearer next-to-this year than last year, still this year
        assertEquals("check-in 3 November (in 23 days)", annotator.annotate("check-in 3 November", now))
    }

    @Test
    fun `month first format and several dates`() {
        assertEquals(
            "from Oct 10 (yesterday) to Oct 12 (tomorrow)",
            annotator.annotate("from Oct 10 to Oct 12", now),
        )
    }

    @Test
    fun `text without dates is unchanged`() {
        val text = "Account number: 4821 7733. Amount due: Rs 1,284.50"
        assertEquals(text, annotator.annotate(text, now))
    }

    @Test
    fun `impossible dates are ignored`() {
        assertEquals("on 31 Feb", annotator.annotate("on 31 Feb", now))
    }
}
