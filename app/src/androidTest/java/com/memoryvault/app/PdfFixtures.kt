package com.memoryvault.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream

/** Builds a small valid PDF with real text, one list of lines per page. */
object PdfFixtures {

    fun simple(vararg pages: List<String>): ByteArray = build(pages.toList(), fontSize = 22, leading = 30)

    /**
     * Pages that look like a document: [fontSize] and [leading] in points, so a page holds about
     * (760 - 50) / leading lines (59 at 9/12). The text is real text, in the PDF's text layer.
     */
    fun compact(pages: List<List<String>>, fontSize: Int = 9, leading: Int = 12): ByteArray = build(pages, fontSize, leading)

    /**
     * A scanned document: every page is a picture of text (monospaced, about 60 characters wide, 31 lines) and the PDF has
     * no text layer, so reading it takes the page-to-picture-to-OCR path.
     */
    fun scanned(pages: List<List<String>>): ByteArray {
        val pdf = PdfDocument()
        val paint = Paint().apply {
            color = Color.BLACK
            textSize = 30f
            typeface = Typeface.MONOSPACE
            isAntiAlias = true
        }
        for ((index, lines) in pages.withIndex()) {
            val bitmap = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            lines.forEachIndexed { i, line -> canvas.drawText(line, 60f, 110f + i * 52f, paint) }
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
            page.canvas.drawBitmap(bitmap, null, RectF(0f, 0f, 595f, 842f), null)
            pdf.finishPage(page)
            bitmap.recycle()
        }
        val out = ByteArrayOutputStream()
        pdf.writeTo(out)
        pdf.close()
        return out.toByteArray()
    }

    /** Text in a PDF string: backslash and parentheses are escaped, and anything outside Latin-1 becomes a question mark. */
    private fun escape(line: String): String = buildString {
        for (c in line) {
            when {
                c == '\\' || c == '(' || c == ')' -> append('\\').append(c)
                c.code > 255 -> append('?')
                else -> append(c)
            }
        }
    }

    private fun build(pages: List<List<String>>, fontSize: Int, leading: Int): ByteArray {
        val objects = ArrayList<String>()
        fun add(body: String): Int {
            objects.add(body)
            return objects.size
        }
        val catalog = add("")
        val pagesObject = add("")
        val font = add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
        val pageIds = ArrayList<Int>()
        for (lines in pages) {
            val content = "BT /F1 $fontSize Tf 60 760 Td $leading TL\n" + lines.joinToString("\n") { "(${escape(it)}) Tj T*" } + "\nET"
            val contentId = add("<< /Length ${content.length} >>\nstream\n$content\nendstream")
            pageIds.add(
                add(
                    "<< /Type /Page /Parent $pagesObject 0 R /MediaBox [0 0 595 842] " +
                        "/Resources << /Font << /F1 $font 0 R >> >> /Contents $contentId 0 R >>",
                ),
            )
        }
        objects[catalog - 1] = "<< /Type /Catalog /Pages $pagesObject 0 R >>"
        objects[pagesObject - 1] =
            "<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pageIds.size} >>"

        val out = StringBuilder("%PDF-1.4\n")
        val offsets = ArrayList<Int>()
        objects.forEachIndexed { i, body ->
            offsets.add(out.length)
            out.append("${i + 1} 0 obj\n$body\nendobj\n")
        }
        val xref = out.length
        out.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { out.append(String.format("%010d 00000 n \n", it)) }
        out.append("trailer\n<< /Size ${objects.size + 1} /Root $catalog 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toString().toByteArray(Charsets.ISO_8859_1)
    }
}
