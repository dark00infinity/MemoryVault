package com.memoryvault.app.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTilingTest {

    // ---- decoding: keep detail, then scale to exactly the limit ----

    @Test
    fun `a 4080 pixel photo is read at 3000 pixels, not halved to 2040`() {
        assertEquals(1, ImageSizing.sampleSizeAtLeast(4080, 3060))
        assertEquals(3000 to 2250, ImageSizing.scaledSize(4080, 3060))
    }

    @Test
    fun `the reduction factor keeps the long side at the limit or more`() {
        for (side in listOf(3000, 3001, 4000, 5999, 6000, 6001, 12000, 24000, 65000)) {
            val sample = ImageSizing.sampleSizeAtLeast(side, side / 2)
            assertTrue("side $side gave $sample", sample >= 1 && (sample and (sample - 1)) == 0)
            assertTrue("side $side / $sample is under the limit", side / sample >= ImageSizing.MAX_SIDE || sample == 1)
            // one step further would go under the limit
            assertTrue(side / (sample * 2) < ImageSizing.MAX_SIDE)
        }
    }

    @Test
    fun `small images are neither reduced nor scaled`() {
        assertEquals(1, ImageSizing.sampleSizeAtLeast(1080, 2400))
        assertEquals(1080 to 2400, ImageSizing.scaledSize(1080, 2400))
        assertEquals(3000 to 3000, ImageSizing.scaledSize(3000, 3000))
    }

    @Test
    fun `scaling keeps the shape and hits the limit exactly`() {
        val (w, h) = ImageSizing.scaledSize(6000, 4500)
        assertEquals(3000, w)
        assertEquals(2250, h)
        val (tw, th) = ImageSizing.scaledSize(1000, 9000)
        assertEquals(9000 / 3, th) // 3000
        assertEquals(333, tw)
    }

    @Test
    fun `invalid sizes are left alone`() {
        assertEquals(1, ImageSizing.sampleSizeAtLeast(0, 100))
        assertEquals(0 to 100, ImageSizing.scaledSize(0, 100))
    }

    // ---- deciding to read again in tiles ----

    @Test
    fun `small lines in a shrunken photo call for a second reading`() {
        assertTrue(OcrTiling.needsFullResolution(listOf(10, 12, 11, 30, 9), shrinkFactor = 1.36))
    }

    @Test
    fun `big lines or a photo that was not shrunk do not`() {
        assertFalse(OcrTiling.needsFullResolution(listOf(30, 32, 28), shrinkFactor = 2.0))
        // Reading the same pixels again would find the same thing.
        assertFalse(OcrTiling.needsFullResolution(listOf(8, 9, 10), shrinkFactor = 1.0))
        assertFalse(OcrTiling.needsFullResolution(emptyList(), shrinkFactor = 3.0))
    }

    @Test
    fun `the middle line height decides, not the smallest`() {
        assertEquals(20, OcrTiling.medianHeight(listOf(4, 20, 22, 21, 19)))
        assertEquals(0, OcrTiling.medianHeight(emptyList()))
        assertFalse(OcrTiling.needsFullResolution(listOf(3, 40, 40, 40, 40), 2.0))
    }

    // ---- the tile layout ----

    @Test
    fun `a photo is cut into at least two by two tiles in reading order`() {
        val tiles = OcrTiling.tiles(4080, 3060)
        assertEquals(4, tiles.size)
        assertTrue("top row first", tiles[0].top == tiles[1].top && tiles[2].top == tiles[3].top && tiles[0].top < tiles[2].top)
        assertTrue("left to right", tiles[0].left < tiles[1].left && tiles[2].left < tiles[3].left)
    }

    @Test
    fun `every pixel is in a tile and no tile leaves the image`() {
        for ((w, h) in listOf(4080 to 3060, 3000 to 4000, 12000 to 9000, 800 to 600, 6001 to 100)) {
            val tiles = OcrTiling.tiles(w, h)
            assertTrue(tiles.all { it.left >= 0 && it.top >= 0 && it.right <= w && it.bottom <= h && it.width > 0 && it.height > 0 })
            assertEquals("left edge covered", 0, tiles.minOf { it.left })
            assertEquals("top edge covered", 0, tiles.minOf { it.top })
            assertEquals("right edge covered", w, tiles.maxOf { it.right })
            assertEquals("bottom edge covered", h, tiles.maxOf { it.bottom })
            // no gaps: sample a grid of points
            for (x in 0 until w step maxOf(1, w / 37)) for (y in 0 until h step maxOf(1, h / 37)) {
                assertTrue("($x, $y) of ${w}x$h is in no tile", tiles.any { x >= it.left && x < it.right && y >= it.top && y < it.bottom })
            }
        }
    }

    @Test
    fun `neighbouring tiles overlap, so a line on an edge is whole in one of them`() {
        val tiles = OcrTiling.tiles(4000, 3000)
        val first = tiles[0]
        val right = tiles[1]
        assertTrue("columns overlap", right.left < first.right)
        val overlap = (first.right - right.left).toDouble() / first.width
        assertTrue("overlap $overlap", overlap in 0.08..0.14)
        assertTrue("rows overlap", tiles[2].top < first.bottom)
    }

    @Test
    fun `a very large photo gets more tiles so that none is longer than the limit`() {
        val tiles = OcrTiling.tiles(12000, 9000)
        assertTrue("tiles: ${tiles.size}", tiles.size >= 16)
        assertTrue(tiles.all { it.width <= ImageSizing.MAX_SIDE + 1 && it.height <= ImageSizing.MAX_SIDE + 1 })
    }

    @Test
    fun `no image gives no tiles`() {
        assertTrue(OcrTiling.tiles(0, 100).isEmpty())
    }

    // ---- merging the text of the tiles ----

    @Test
    fun `a line repeated in the overlap is kept once`() {
        val merged = OcrTiling.merge(listOf("Total Rs 500\nGST 18%", "GST 18%\nThank you"))
        assertEquals("Total Rs 500\nGST 18%\nThank you", merged)
    }

    @Test
    fun `lines that only look alike are all kept and nothing is reordered`() {
        val merged = OcrTiling.merge(listOf("Rs 500", "Rs 5000", "Rs 500"))
        // The last "Rs 500" is not in the tile before it, so it is a different line on the page.
        assertEquals("Rs 500\nRs 5000\nRs 500", merged)
    }

    @Test
    fun `blank lines and empty tiles are dropped`() {
        assertEquals("a\nb", OcrTiling.merge(listOf("a\n\n  \n", "", "b")))
        assertEquals("", OcrTiling.merge(emptyList()))
    }

    @Test
    fun `readable characters count letters and digits only`() {
        assertEquals(6, OcrTiling.readableCharacters("Rs 1,500!"))
        assertEquals(0, OcrTiling.readableCharacters(" .,; \n"))
    }
}
