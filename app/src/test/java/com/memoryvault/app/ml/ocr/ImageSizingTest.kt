package com.memoryvault.app.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageSizingTest {

    @Test
    fun `small images are not downsampled`() {
        assertEquals(1, ImageSizing.sampleSize(1080, 2400))
        assertEquals(1, ImageSizing.sampleSize(3000, 3000))
    }

    @Test
    fun `a typical 12 megapixel photo needs a factor of 2`() {
        assertEquals(2, ImageSizing.sampleSize(4000, 3000))
    }

    @Test
    fun `a 48 megapixel photo needs a factor of 4`() {
        assertEquals(4, ImageSizing.sampleSize(8000, 6000))
    }

    @Test
    fun `the factor is always a power of two`() {
        for (side in listOf(3001, 5000, 9000, 12000, 20000, 65000)) {
            val s = ImageSizing.sampleSize(side, 100)
            assertTrue("side $side gave $s", s > 0 && (s and (s - 1)) == 0)
        }
    }

    @Test
    fun `the decoded size never exceeds the limit`() {
        for (side in listOf(3001, 6000, 6001, 12000, 30000)) {
            val s = ImageSizing.sampleSize(side, side / 2)
            assertTrue(side / s <= ImageSizing.MAX_SIDE)
        }
    }

    @Test
    fun `the longest side decides`() {
        assertEquals(ImageSizing.sampleSize(8000, 100), ImageSizing.sampleSize(100, 8000))
    }

    @Test
    fun `invalid dimensions give 1`() {
        assertEquals(1, ImageSizing.sampleSize(0, 0))
        assertEquals(1, ImageSizing.sampleSize(-5, 100))
        assertEquals(1, ImageSizing.sampleSize(100, 100, maxSide = 0))
    }

    @Test
    fun `a panorama is handled`() {
        assertEquals(8, ImageSizing.sampleSize(20000, 1000))
    }
}
