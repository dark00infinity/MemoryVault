package com.memoryvault.app.ml.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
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
 * Makes PDFs searchable without any extra library: each page is drawn with Android's own
 * PdfRenderer and read with the same on-device OCR used for photos. This handles scanned PDFs
 * as well as ones with real text, and nothing leaves the phone.
 */
@Singleton
class PdfTextExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ocrService: OcrService,
) {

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
                renderer.use { readPages(it) }
            }
        } finally {
            temp.delete()
        }
    }

    private suspend fun readPages(renderer: PdfRenderer): String {
        val text = StringBuilder()
        for (index in 0 until minOf(renderer.pageCount, MAX_PAGES)) {
            currentCoroutineContext().ensureActive()
            val pageText = readPage(renderer, index).trim()
            if (pageText.isNotEmpty()) {
                if (text.isNotEmpty()) text.append("\n\n")
                text.append(pageText)
            }
        }
        return text.toString()
    }

    private suspend fun readPage(renderer: PdfRenderer, index: Int): String {
        renderer.openPage(index).use { page ->
            val (width, height) = PdfPageSizing.renderSize(page.width, page.height)
            val bitmap = try {
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            } catch (e: OutOfMemoryError) {
                return ""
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
        /** Enough for bills, statements and letters; keeps indexing time and memory bounded. */
        const val MAX_PAGES = 20
    }
}
