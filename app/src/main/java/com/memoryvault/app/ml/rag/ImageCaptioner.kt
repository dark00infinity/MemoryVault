package com.memoryvault.app.ml.rag

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import com.memoryvault.app.ml.ocr.ImageOrientation
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Generates a concise factual description for photos that contain little or no readable text,
 * so personal photos become searchable alongside screenshots and documents.
 */
interface ImageCaptioner {
    /** True when an on-device vision-capable model is available to describe images. */
    suspend fun isAvailable(): Boolean = false

    /** Returns a short plain-text description of [imageBytes], or null when unavailable or unreadable. */
    suspend fun describe(imageBytes: ByteArray): String?

    /** Answers [question] directly from [imageBytes] when text/caption RAG had no answer. */
    suspend fun answerImage(imageBytes: ByteArray, question: String): String? = null
}

object NoImageCaptioner : ImageCaptioner {
    override suspend fun describe(imageBytes: ByteArray): String? = null
}

/** Downscales and rotates raw image bytes into a compact upright JPEG for the vision encoder. */
object ImageCaptioning {

    const val MAX_SIDE = 896
    const val JPEG_QUALITY = 85

    fun prepareJpeg(bytes: ByteArray, maxSide: Int = MAX_SIDE): ByteArray? =
        prepareUprightBitmap(bytes, maxSide) { upright ->
            ByteArrayOutputStream().also { out ->
                upright.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }.toByteArray()
        }

    /**
     * Downscales, EXIF-rotates, and encodes [bytes] as an uncompressed 32-bit BGRA Top-Down TGA
     * image (from Google AI Edge Gallery's ImageUtils) so vision Q&A and captioning receive
     * lossless pixels without JPEG ringing on tiny text and digits.
     */
    fun prepareVisionBytes(bytes: ByteArray, maxSide: Int = MAX_SIDE): ByteArray? =
        prepareUprightBitmap(bytes, maxSide, ::encodeTga)

    /** Encodes [bitmap] into a Top-Down 32-bit BGRA TGA byte array, copying hardware bitmaps safely. */
    fun encodeTga(bitmap: Bitmap): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        val isHardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE
        if (isHardware) {
            val software = checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false)) {
                "Failed to copy hardware bitmap"
            }
            try {
                software.getPixels(pixels, 0, width, 0, 0, width, height)
            } finally {
                software.recycle()
            }
        } else {
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        }

        val tgaData = ByteArray(20 + width * height * 4)
        val buffer = ByteBuffer.wrap(tgaData).order(ByteOrder.LITTLE_ENDIAN)
        tgaData[0] = 2 // 2-byte dummy ID length for 4-byte pixel alignment
        tgaData[2] = 2 // Uncompressed True-color
        tgaData[12] = (width and 0xFF).toByte()
        tgaData[13] = ((width shr 8) and 0xFF).toByte()
        tgaData[14] = (height and 0xFF).toByte()
        tgaData[15] = ((height shr 8) and 0xFF).toByte()
        tgaData[16] = 32
        tgaData[17] = 0x28 // Top-down, 8 alpha bits
        buffer.position(20)
        buffer.asIntBuffer().put(pixels)
        return tgaData
    }

    private inline fun prepareUprightBitmap(
        bytes: ByteArray,
        maxSide: Int,
        encode: (Bitmap) -> ByteArray,
    ): ByteArray? {
        if (bytes.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            if (longest <= 0) return null
            var sample = 1
            while (longest / (sample * 2) >= maxSide) sample *= 2
            val decoded = BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return null
            val curLongest = maxOf(decoded.width, decoded.height)
            val scaled = if (curLongest <= maxSide) decoded else {
                val ratio = maxSide.toDouble() / curLongest
                val w = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val h = (decoded.height * ratio).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, w, h, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            }
            val upright = ImageOrientation.of(bytes).apply(scaled)
            try {
                encode(upright)
            } finally {
                upright.recycle()
            }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }
}
