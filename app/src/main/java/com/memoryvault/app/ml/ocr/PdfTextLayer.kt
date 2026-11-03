package com.memoryvault.app.ml.ocr

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.pdf.RenderParams
import androidx.pdf.SandboxedPdfLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * The text that a digital PDF carries itself (as opposed to a scan, which is only a picture of text). Reading it is exact:
 * digits and non-Latin scripts come out as they were written, where reading a picture of the page loses some.
 */
interface PdfTextLayer {
    /** The text of each of the first [pageCount] pages of [file]; an entry is null when that page could not be read. Empty when the layer cannot be read at all. */
    suspend fun pages(file: File, pageCount: Int): List<String?>
}

/** Which pages need to be read as pictures. */
object PdfPageText {
    /** A page whose text layer holds fewer letters and digits than this is taken to be a scan (or a picture with a caption). */
    const val MIN_READABLE_CHARACTERS = 50

    fun usable(layerText: String?): Boolean =
        layerText != null && layerText.count { it.isLetterOrDigit() } >= MIN_READABLE_CHARACTERS
}

/**
 * Reads the text layer with Jetpack's androidx.pdf, which opens the file in an isolated process (a damaged or hostile
 * PDF can crash the reader but not the app). Any failure gives an empty list, and the caller reads the pages as pictures.
 */
class SandboxedTextLayer(private val context: Context) : PdfTextLayer {

    override suspend fun pages(file: File, pageCount: Int): List<String?> = try {
        // A reader process that does not start must not hold the file's processing for ever.
        kotlinx.coroutines.withTimeout(TIMEOUT_MILLIS) { readPages(file, pageCount) }
    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
        Log.w(TAG, "The PDF text layer took longer than ${TIMEOUT_MILLIS / 1000} s; reading the pages as pictures")
        emptyList()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "The PDF text layer could not be read; reading the pages as pictures", e)
        emptyList()
    }

    private suspend fun readPages(file: File, pageCount: Int): List<String?> {
        val loader = SandboxedPdfLoader(context, Dispatchers.IO)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            val params = RenderParams(RenderParams.RENDER_MODE_FOR_DISPLAY, RenderParams.FLAG_RENDER_NONE, RenderParams.RENDER_FORM_CONTENT_DISABLED)
            loader.openDocument(Uri.fromFile(file), descriptor, null, params).use { document ->
                val count = minOf(pageCount, document.pageCount)
                List(count) { index ->
                    try {
                        document.getPageContent(index)?.textContents?.joinToString("\n") { it.text }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Page $index has no readable text layer", e)
                        null
                    }
                }
            }
        }
    }

    private companion object {
        const val TAG = "PdfTextLayer"

        /** The reader normally answers within a second or two; a process that does not start is given up on after this. */
        const val TIMEOUT_MILLIS = 20_000L
    }
}
