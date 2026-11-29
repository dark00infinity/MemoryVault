package com.memoryvault.app.ml.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.util.Log
import android.os.ParcelFileDescriptor
import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.common.util.TempFiles
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Makes PDFs searchable. A page that carries its own text (a digital PDF) is read from that text layer, which is exact;
 * a page that does not (a scan, or a page that is mostly a picture) is drawn with Android's own PdfRenderer and read
 * with the same on-device OCR used for photos. If the text layer cannot be read at all, every page is read as a picture,
 * as before. Nothing leaves the phone.
 */
@Singleton
class PdfTextExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ocrService: OcrService,
) {

    /** The reader of the text a PDF carries itself; replaced in tests. */
    @androidx.annotation.VisibleForTesting
    internal var textLayer: PdfTextLayer = SandboxedTextLayer(context)

    /**
     * Text of the first [MAX_PAGES] pages, pages separated by a blank line.
     * Throws [UserFacingException] for PDFs that cannot be opened.
     */
    suspend fun extract(pdfBytes: ByteArray): String = withContext(Dispatchers.IO) {
        if (pdfBytes.isEmpty()) return@withContext ""
        // PdfRenderer needs a real file; the stored copy is encrypted, so use a short-lived
        // plain copy in the app's private cache and always delete it.
        val temp = File.createTempFile(TempFiles.PDF_PREFIX, ".pdf", context.cacheDir)
        try {
            temp.writeBytes(pdfBytes)
            ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                val renderer = try {
                    PdfRenderer(descriptor)
                } catch (e: SecurityException) {
                    throw UserFacingException(UserMessage.PDF_PASSWORD_PROTECTED, cause = e)
                } catch (e: IOException) {
                    throw UserFacingException(UserMessage.PDF_UNREADABLE, cause = e)
                }
                renderer.use { readPages(it, temp) }
            }
        } finally {
            temp.delete()
        }
    }

    private suspend fun readPages(renderer: PdfRenderer, file: File): String {
        val layer = textLayer.pages(file, minOf(renderer.pageCount, MAX_TEXT_LAYER_PAGES))
        val text = StringBuilder()
        var fromLayer = 0
        var fromPicture = 0
        var unread: UserFacingException? = null
        for (index in 0 until minOf(renderer.pageCount, MAX_TEXT_LAYER_PAGES)) {
            currentCoroutineContext().ensureActive()
            if (text.length >= MAX_CHARACTERS) break
            val layerText = layer.getOrNull(index)
            val pageText = when {
                PdfPageText.usable(layerText) -> layerText!!.also { fromLayer++ }
                // Reading a page as a picture is slow, so only the first pages are.
                index < MAX_PAGES -> try {
                    readPage(renderer, index).also { fromPicture++ }
                } catch (e: UserFacingException) {
                    // The other pages are still read; what little this one carries as text is kept.
                    unread = e
                    layerText.orEmpty()
                }
                else -> layerText.orEmpty()
            }.trim()
            if (pageText.isNotEmpty()) {
                if (text.isNotEmpty()) text.append("\n\n")
                text.append(pageText)
            }
        }
        Log.i(TAG, "PDF read: $fromLayer pages from the text layer, $fromPicture as pictures")
        // Nothing at all, and not because there was nothing to find.
        unread?.let { if (text.isEmpty()) throw it }
        return text.toString().take(MAX_CHARACTERS)
    }

    private suspend fun readPage(renderer: PdfRenderer, index: Int): String {
        renderer.openPage(index).use { page ->
            val (width, height) = PdfPageSizing.renderSize(page.width, page.height)
            val bitmap = try {
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            } catch (e: OutOfMemoryError) {
                throw UserFacingException(UserMessage.OCR_FAILED, cause = e)
            }
            return try {
                // PdfRenderer draws on a transparent canvas; text recognition needs a white page.
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                ocrService.recognizeText(bitmap)
            } finally {
                bitmap.recycle()
            }
        }
    }

    companion object {
        private const val TAG = "PdfTextExtractor"

        /** Pages that may be read as pictures; enough for bills, statements and letters, and it keeps indexing time and memory bounded. */
        const val MAX_PAGES = 20

        /** Pages that may be read from the text layer, which is cheap. */
        const val MAX_TEXT_LAYER_PAGES = 200

        /** Longest text kept from one PDF. */
        const val MAX_CHARACTERS = 200_000
    }
}
