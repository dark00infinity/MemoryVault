package com.memoryvault.app.ml.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.core.os.LocaleListCompat
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

private const val OPTIONS = "ocr_options"
private const val KEY_DEVANAGARI = "read_devanagari"

@Singleton
class OcrService @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    // Made only when it is needed: the Devanagari model is large and most people never use it.
    private val devanagariRecognizer by lazy { TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build()) }

    private val options = context.getSharedPreferences(OPTIONS, Context.MODE_PRIVATE)

    /** Whether Devanagari text (Hindi, Marathi, Nepali ...) is read as well as Latin text. On by default when the phone's languages include one written in it. */
    fun readsDevanagari(): Boolean =
        options.getBoolean(KEY_DEVANAGARI, OcrScripts.anyDevanagari(LocaleListCompat.getAdjustedDefault().let { list -> (0 until list.size()).mapNotNull { list.get(it) } }))

    fun setReadsDevanagari(on: Boolean) {
        options.edit().putBoolean(KEY_DEVANAGARI, on).apply()
    }

    suspend fun recognizeText(uri: Uri): String = withContext(Dispatchers.IO) {
        val image = runCatching { InputImage.fromFilePath(context, uri) }.getOrNull()
            ?: return@withContext ""
        recognize(image)?.text.orEmpty()
    }

    /** The pixel size of the image in [bytes] and the bitmap decoded at [ImageSizing.MAX_SIDE], so that a huge photo cannot cause an out-of-memory crash. */
    private class Decoded(val bitmap: Bitmap, val originalWidth: Int, val originalHeight: Int) {
        /** How much smaller the decoded image is than the original (1.0 when it was not shrunk). */
        val shrinkFactor: Double get() = maxOf(originalWidth, originalHeight).toDouble() / maxOf(bitmap.width, bitmap.height)
    }

    private fun decodeBounded(bytes: ByteArray): Decoded? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            // The largest power-of-two reduction that keeps the long side at MAX_SIDE or more, then an exact, filtered scale to
            // MAX_SIDE: a 4080-pixel photo is read at 3000 pixels, not halved to 2040 (fine print is easily lost in that).
            val options = BitmapFactory.Options().apply {
                inSampleSize = ImageSizing.sampleSizeAtLeast(bounds.outWidth, bounds.outHeight)
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
            val (width, height) = ImageSizing.scaledSize(decoded.width, decoded.height)
            val bitmap = if (width == decoded.width && height == decoded.height) decoded
            else Bitmap.createScaledBitmap(decoded, width, height, true).also { if (it !== decoded) decoded.recycle() }
            Decoded(bitmap, bounds.outWidth, bounds.outHeight)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /**
     * Reads [image] with the Latin recognizer and, when Devanagari is switched on, with the Devanagari one too, and keeps
     * the reading with more letters and digits (whether the Devanagari recognizer also reads Latin is not something to
     * rely on). Null when both fail.
     */
    private suspend fun recognize(image: InputImage): com.google.mlkit.vision.text.Text? {
        val latin = run(recognizer, image)
        if (!readsDevanagari()) return latin
        val devanagari = run(devanagariRecognizer, image)
        return listOfNotNull(latin, devanagari).maxByOrNull { OcrTiling.readableCharacters(it.text) }
    }

    /** One recognizer on one image; null when it fails or takes longer than 30 seconds. */
    private suspend fun run(client: com.google.mlkit.vision.text.TextRecognizer, image: InputImage): com.google.mlkit.vision.text.Text? =
        withTimeoutOrNull(30_000L) {
            suspendCancellableCoroutine<com.google.mlkit.vision.text.Text?> { cont ->
                client.process(image)
                    .addOnSuccessListener { result -> cont.resume(result) }
                    .addOnFailureListener { cont.resume(null) }
            }
        }

    /** The height in pixels of every line the recognizer found. */
    private fun lineHeights(text: com.google.mlkit.vision.text.Text): List<Int> =
        text.textBlocks.flatMap { it.lines }.mapNotNull { it.boundingBox?.height() }

    /**
     * Reads [bytes] again in tiles, each decoded at the original resolution, and returns the text of all of them in
     * reading order. Null when the image cannot be tiled (for example it cannot be decoded by region).
     */
    private suspend fun recognizeInTiles(bytes: ByteArray, width: Int, height: Int): String? {
        val decoder = try {
            @Suppress("DEPRECATION")
            android.graphics.BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        } catch (e: Exception) {
            null
        } ?: return null
        try {
            val texts = ArrayList<String>()
            for (tile in OcrTiling.tiles(width, height)) {
                val piece = try {
                    decoder.decodeRegion(android.graphics.Rect(tile.left, tile.top, tile.right, tile.bottom), BitmapFactory.Options())
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                } ?: continue
                texts.add(recognize(InputImage.fromBitmap(piece, 0))?.text.orEmpty())
                piece.recycle()
            }
            return OcrTiling.merge(texts)
        } finally {
            decoder.recycle()
        }
    }

    /** Recognises text in an already decoded image, for example a rendered PDF page. */
    suspend fun recognizeText(bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        recognize(InputImage.fromBitmap(bitmap, 0))?.text.orEmpty()
    }

    suspend fun recognizeText(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) return@withContext ""
        val decoded = decodeBounded(bytes) ?: return@withContext ""
        val first = recognize(InputImage.fromBitmap(decoded.bitmap, 0)) ?: return@withContext ""
        // Fine print: lines under about 16 pixels are read badly, and a photo that was shrunk to fit has more pixels per
        // character in the original. Read it again in tiles at full resolution and keep whichever reading has more text.
        if (!OcrTiling.needsFullResolution(lineHeights(first), decoded.shrinkFactor)) return@withContext first.text
        val tiled = recognizeInTiles(bytes, decoded.originalWidth, decoded.originalHeight)
        if (tiled != null && OcrTiling.readableCharacters(tiled) > OcrTiling.readableCharacters(first.text)) tiled else first.text
    }
}


