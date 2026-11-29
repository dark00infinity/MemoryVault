@file:Suppress("ExifInterface") // The platform class reads the one tag needed here; minSdk 29 has the stream form.

package com.memoryvault.app.ml.ocr

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream

/**
 * How a stored image has to be turned to stand upright. Many cameras save the pixels as the sensor saw them and record
 * the turn beside them (the EXIF orientation tag), which BitmapFactory ignores.
 *
 * The stored image is first turned [degrees] clockwise (0, 90, 180 or 270) and then, when [mirrored], flipped left to right.
 */
data class ImageOrientation(val degrees: Int, val mirrored: Boolean) {

    private val sideways: Boolean get() = degrees == 90 || degrees == 270

    /** The size of the upright image made from a stored one of [width] x [height]. */
    fun uprightSize(width: Int, height: Int): Pair<Int, Int> = if (sideways) height to width else width to height

    /** The part of the stored image ([width] x [height]) that becomes [upright] in the upright one. */
    fun toStored(upright: PixelRect, width: Int, height: Int): PixelRect {
        val uprightWidth = uprightSize(width, height).first
        val r = if (mirrored) PixelRect(uprightWidth - upright.right, upright.top, uprightWidth - upright.left, upright.bottom) else upright
        return when (degrees) {
            90 -> PixelRect(r.top, height - r.right, r.bottom, height - r.left)
            180 -> PixelRect(width - r.right, height - r.bottom, width - r.left, height - r.top)
            270 -> PixelRect(width - r.bottom, r.left, width - r.top, r.right)
            else -> r
        }
    }

    /** [bitmap] upright. A new bitmap replaces it (and it is recycled) unless it already is. */
    fun apply(bitmap: Bitmap): Bitmap {
        if (this == UPRIGHT) return bitmap
        val matrix = Matrix().apply {
            setRotate(degrees.toFloat())
            if (mirrored) postScale(-1f, 1f)
        }
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }

    companion object {
        val UPRIGHT = ImageOrientation(0, false)

        /** The orientation an EXIF tag value (1 to 8) stands for; any other value means upright. */
        fun fromExif(value: Int): ImageOrientation = when (value) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ImageOrientation(0, true)
            ExifInterface.ORIENTATION_ROTATE_180 -> ImageOrientation(180, false)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> ImageOrientation(180, true)
            ExifInterface.ORIENTATION_TRANSPOSE -> ImageOrientation(90, true)
            ExifInterface.ORIENTATION_ROTATE_90 -> ImageOrientation(90, false)
            ExifInterface.ORIENTATION_TRANSVERSE -> ImageOrientation(270, true)
            ExifInterface.ORIENTATION_ROTATE_270 -> ImageOrientation(270, false)
            else -> UPRIGHT
        }

        /** The orientation recorded in an image file; upright when it records none or cannot be read. */
        fun of(bytes: ByteArray): ImageOrientation = try {
            fromExif(
                ExifInterface(ByteArrayInputStream(bytes))
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL),
            )
        } catch (e: Exception) {
            UPRIGHT
        }
    }
}
