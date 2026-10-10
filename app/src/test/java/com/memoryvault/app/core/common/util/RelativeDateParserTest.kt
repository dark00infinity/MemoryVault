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
}
