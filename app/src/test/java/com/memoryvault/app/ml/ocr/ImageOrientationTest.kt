package com.memoryvault.app.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ImageOrientationTest {

    /** The start of a JPEG file whose only content is an EXIF block with the orientation tag set to [orientation]. */
    private fun jpegWithOrientation(orientation: Int): ByteArray {
        val tiff = byteArrayOf(
            'M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, // big endian, first directory at 8
            0, 1, // one entry
            0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, // Orientation, SHORT, one value
            0, 0, 0, 0, // no further directory
        )
        val exif = "Exif".toByteArray() + byteArrayOf(0, 0) + tiff
        return ByteArrayOutputStream().apply {
            write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte()))
            write(0)
            write(exif.size + 2)
            write(exif)
            write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        }.toByteArray()
    }

    @Test
    fun `the orientation is read from the file`() {
        assertEquals(ImageOrientation(90, false), ImageOrientation.of(jpegWithOrientation(6)))
        assertEquals(ImageOrientation(270, false), ImageOrientation.of(jpegWithOrientation(8)))
        assertEquals(ImageOrientation(180, false), ImageOrientation.of(jpegWithOrientation(3)))
    }

    @Test
    fun `a file that records nothing, or is not an image, is upright`() {
        assertEquals(ImageOrientation.UPRIGHT, ImageOrientation.of(jpegWithOrientation(1)))
        assertEquals(ImageOrientation.UPRIGHT, ImageOrientation.of("not an image".toByteArray()))
        assertEquals(ImageOrientation.UPRIGHT, ImageOrientation.of(ByteArray(0)))
    }

    @Test
    fun `a sideways photo swaps width and height`() {
        assertEquals(3000 to 4000, ImageOrientation.fromExif(6).uprightSize(4000, 3000))
        assertEquals(4000 to 3000, ImageOrientation.fromExif(3).uprightSize(4000, 3000))
    }

    @Test
    fun `the top left of a photo turned a quarter comes from the bottom left of the stored one`() {
        assertEquals(PixelRect(0, 2900, 200, 3000), ImageOrientation.fromExif(6).toStored(PixelRect(0, 0, 100, 200), 4000, 3000))
    }

    @Test
    fun `for every orientation a stored part turns back into the upright part it was asked for`() {
        val width = 400
        val height = 300
        val upright = PixelRect(10, 20, 110, 70)
        for (value in 1..8) {
            val orientation = ImageOrientation.fromExif(value)
            val stored = orientation.toStored(upright, width, height)
            // Forward: turn clockwise, then mirror.
            val turned = when (orientation.degrees) {
                90 -> PixelRect(height - stored.bottom, stored.left, height - stored.top, stored.right)
                180 -> PixelRect(width - stored.right, height - stored.bottom, width - stored.left, height - stored.top)
                270 -> PixelRect(stored.top, width - stored.right, stored.bottom, width - stored.left)
                else -> stored
            }
            val uprightWidth = orientation.uprightSize(width, height).first
            val back = if (orientation.mirrored) PixelRect(uprightWidth - turned.right, turned.top, uprightWidth - turned.left, turned.bottom) else turned
            assertEquals("orientation $value", upright, back)
        }
    }
}
