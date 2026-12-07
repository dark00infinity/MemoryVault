package com.memoryvault.app.ml.rag

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.memoryvault.app.ml.ocr.ImageOrientation
import java.io.ByteArrayOutputStream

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

    fun prepareJpeg(bytes: ByteArray, maxSide: Int = MAX_SIDE): ByteArray? {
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
                ByteArrayOutputStream().also { out ->
                    upright.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                }.toByteArray()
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
