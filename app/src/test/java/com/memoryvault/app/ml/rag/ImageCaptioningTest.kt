package com.memoryvault.app.ml.rag

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ImageCaptioningTest {

    @Test
    fun `encodeTga writes uncompressed 32-bit top-down BGRA header and pixels`() {
        val bmp = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888)
        bmp.setPixel(0, 0, Color.argb(255, 0x12, 0x34, 0x56))
        bmp.setPixel(3, 2, Color.argb(255, 0xAA, 0xBB, 0xCC))

        val tga = ImageCaptioning.encodeTga(bmp)
        bmp.recycle()

        assertEquals(20 + 4 * 3 * 4, tga.size)
        assertEquals(2, tga[0].toInt() and 0xFF) // id length
        assertEquals(2, tga[2].toInt() and 0xFF) // uncompressed true-color
        val width = (tga[12].toInt() and 0xFF) or ((tga[13].toInt() and 0xFF) shl 8)
        val height = (tga[14].toInt() and 0xFF) or ((tga[15].toInt() and 0xFF) shl 8)
        assertEquals(4, width)
        assertEquals(3, height)
        assertEquals(32, tga[16].toInt() and 0xFF)
        assertEquals(0x28, tga[17].toInt() and 0xFF) // top-down, 8 alpha bits

        // Top-left pixel at byte offset 20 in little-endian ARGB int (BGRA bytes)
        assertEquals(0x56, tga[20].toInt() and 0xFF)
        assertEquals(0x34, tga[21].toInt() and 0xFF)
        assertEquals(0x12, tga[22].toInt() and 0xFF)
        assertEquals(0xFF, tga[23].toInt() and 0xFF)
    }

    @Test
    fun `prepareVisionBytes downscales large images into TGA and rejects empty bytes`() {
        assertNull(ImageCaptioning.prepareVisionBytes(ByteArray(0)))

        val large = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        val png = ByteArrayOutputStream().also {
            large.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        large.recycle()

        val tga = ImageCaptioning.prepareVisionBytes(png, maxSide = 64)
        assertNotNull(tga)
        val bytes = tga!!
        val width = (bytes[12].toInt() and 0xFF) or ((bytes[13].toInt() and 0xFF) shl 8)
        val height = (bytes[14].toInt() and 0xFF) or ((bytes[15].toInt() and 0xFF) shl 8)
        assertTrue("longest side should be capped at 64, was ${width}x$height", maxOf(width, height) <= 64)
        assertEquals(20 + width * height * 4, bytes.size)
    }
}
