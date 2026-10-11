package com.memoryvault.app.ml.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleLabelTest {

    @Test
    fun `descriptive file names become words`() {
        assertEquals("flight ticket", TitleLabel.of("flight_ticket"))
        assertEquals("doctor appointment", TitleLabel.of("Doctor Appointment"))
        assertEquals("electricity bill", TitleLabel.of("electricity-bill"))
    }

    @Test
    fun `words with digits are dropped as codes`() {
        assertEquals("img", TitleLabel.of("IMG_2041"))
        assertEquals("screenshot", TitleLabel.of("Screenshot_20261011"))
        assertEquals("bill", TitleLabel.of("bill 5530"))
    }

    @Test
    fun `an empty or symbol only name gives nothing`() {
        assertEquals("", TitleLabel.of(""))
        assertEquals("", TitleLabel.of("___---"))
    }

    @Test
    fun `non latin names keep their vowel signs`() {
        assertEquals("बिजली बिल", TitleLabel.of("बिजली_बिल"))
    }
}
