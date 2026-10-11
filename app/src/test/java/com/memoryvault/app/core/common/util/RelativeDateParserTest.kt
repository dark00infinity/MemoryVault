package com.memoryvault.app.core.common.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.concurrent.TimeUnit

class RelativeDateParserTest {

    private val parser = RelativeDateParser()
    private val dayMillis = TimeUnit.DAYS.toMillis(1)

    // Fixed reference instant so tests are deterministic regardless of when they run.
    private val now = Calendar.getInstance().apply {
        set(2026, Calendar.SEPTEMBER, 16, 15, 30, 0) // a Wednesday
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun `no date phrase returns null`() {
        assertNull(parser.parse("electricity bill", now))
    }

    @Test
    fun `today range contains now and spans one day`() {
        val range = parser.parse("bill from today", now)
        requireNotNull(range)
        assertTrue(now in range)
        assertEquals(dayMillis, range.last + 1 - range.first)
    }

    @Test
    fun `yesterday range ends exactly where today begins`() {
        val today = parser.parse("today", now)!!
        val yesterday = parser.parse("bill from yesterday", now)!!
        assertEquals(today.first, yesterday.last + 1)
        assertEquals(dayMillis, yesterday.last + 1 - yesterday.first)
        assertTrue(now !in yesterday)
    }

    @Test
    fun `last week range precedes this week range`() {
        val thisWeek = parser.parse("bills from this week", now)!!
        val lastWeek = parser.parse("bills from last week", now)!!
        assertEquals(thisWeek.first, lastWeek.last + 1)
        assertTrue(now in thisWeek)
        assertTrue(now !in lastWeek)
    }

    @Test
    fun `last month range precedes this month range`() {
        val thisMonth = parser.parse("bills from this month", now)!!
        val lastMonth = parser.parse("bills from last month", now)!!
        assertEquals(thisMonth.first, lastMonth.last + 1)
        assertTrue(now in thisMonth)
        assertTrue(now !in lastMonth)
    }

    @Test
    fun `is case insensitive`() {
        assertNull(parser.parse("Electricity Bill", now))
        assertTrue(parser.parse("Bill From LAST WEEK", now) != null)
    }

    private fun dayOf(range: LongRange): Triple<Int, Int, Int> {
        val c = Calendar.getInstance().apply { timeInMillis = range.first }
        return Triple(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `explicit day without year picks the latest such day not after now`() {
        // now is 16 Sep 2026, so 12 Oct has not happened yet this year
        assertEquals(Triple(2025, Calendar.OCTOBER, 12), dayOf(parser.parse("document uploaded on 12 oct", now)!!))
        // 5 Sep already happened this year
        assertEquals(Triple(2026, Calendar.SEPTEMBER, 5), dayOf(parser.parse("bill from sep 5th", now)!!))
    }

    @Test
    fun `explicit day with year and long month name`() {
        assertEquals(Triple(2024, Calendar.DECEMBER, 31), dayOf(parser.parse("files from 31 December 2024", now)!!))
    }

    @Test
    fun `explicit day spans exactly one day`() {
        val range = parser.parse("12 oct", now)!!
        assertEquals(dayMillis, range.last + 1 - range.first)
    }

    @Test
    fun `invalid calendar day is ignored`() {
        assertNull(parser.parse("bill from 31 feb", now))
    }

    @Test
    fun `the word may alone is not a date`() {
        assertNull(parser.parse("may I see my insurance", now))
    }

    @Test
    fun `n days ago`() {
        val today = parser.parse("today", now)!!
        val range = parser.parse("receipt from 3 days ago", now)!!
        assertEquals(today.first - 3 * dayMillis, range.first)
    }

    @Test
    fun `last weekday is never today`() {
        // now is a Wednesday
        assertEquals(Triple(2026, Calendar.SEPTEMBER, 11), dayOf(parser.parse("what did I save last friday", now)!!))
        assertEquals(Triple(2026, Calendar.SEPTEMBER, 9), dayOf(parser.parse("last wednesday", now)!!))
    }

    @Test
    fun `day before yesterday`() {
        val today = parser.parse("today", now)!!
        assertEquals(today.first - 2 * dayMillis, parser.parse("the day before yesterday", now)!!.first)
    }
}
