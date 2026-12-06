package com.memoryvault.app.feature_upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class CaptureDatesTest {

    @Test
    fun `parses EXIF datetime format`() {
        val millis = CaptureDates.parseExifDate("2024:06:02 15:37:11")
        assertNotNull(millis)
        val cal = Calendar.getInstance().apply { timeInMillis = millis!! }
        assertEquals(2024, cal.get(Calendar.YEAR))
        assertEquals(Calendar.JUNE, cal.get(Calendar.MONTH))
        assertEquals(2, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(15, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `extracts capture timestamp from screenshot and camera filenames`() {
        val shot = CaptureDates.filenameTimestamp("Screenshot_20261023_222138.jpg")
        assertNotNull(shot)
        val cal = Calendar.getInstance().apply { timeInMillis = shot!! }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.OCTOBER, cal.get(Calendar.MONTH))
        assertEquals(23, cal.get(Calendar.DAY_OF_MONTH))

        assertNotNull(CaptureDates.filenameTimestamp("IMG_20250123_151119.jpg"))
        assertNull(CaptureDates.filenameTimestamp("electricity_bill.png"))
    }
}
