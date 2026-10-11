package com.memoryvault.app.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPageSizingTest {

    @Test
    fun `an A4 page is drawn at twice its size`() {
        assertEquals(1190 to 1684, PdfPageSizing.renderSize(595, 842))
    }

    @Test
    fun `a US letter page is drawn at twice its size`() {
        assertEquals(1224 to 1584, PdfPageSizing.renderSize(612, 792))
    }

    @Test
    fun `a huge page is scaled down to the limit`() {
        val (w, h) = PdfPageSizing.renderSize(5000, 3000)
        assertEquals(PdfPageSizing.MAX_SIDE, w)
        assertTrue(h < w)
    }

    @Test
    fun `the aspect ratio is kept`() {
        val (w, h) = PdfPageSizing.renderSize(2000, 1000)
        assertEquals(2.0, w.toDouble() / h, 0.01)
    }

    @Test
    fun `a tiny page is still at least one pixel`() {
        val (w, h) = PdfPageSizing.renderSize(1, 1)
        assertTrue(w >= 1 && h >= 1)
    }

    @Test
    fun `landscape and portrait use the same limit`() {
        val portrait = PdfPageSizing.renderSize(3000, 6000)
        val landscape = PdfPageSizing.renderSize(6000, 3000)
        assertEquals(portrait.first, landscape.second)
        assertEquals(portrait.second, landscape.first)
    }

    @Test
    fun `invalid sizes give a single pixel`() {
        assertEquals(1 to 1, PdfPageSizing.renderSize(0, 100))
        assertEquals(1 to 1, PdfPageSizing.renderSize(100, -1))
    }

    @Test
    fun `the result never exceeds the limit`() {
        for (side in listOf(100, 1200, 1201, 2400, 5000, 20000)) {
            val (w, h) = PdfPageSizing.renderSize(side, side / 2 + 1)
            assertTrue(maxOf(w, h) <= PdfPageSizing.MAX_SIDE)
        }
    }
}
