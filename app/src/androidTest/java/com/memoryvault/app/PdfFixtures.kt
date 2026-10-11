package com.memoryvault.app

/** Builds a small valid PDF with real text, one list of lines per page. */
object PdfFixtures {

    fun simple(vararg pages: List<String>): ByteArray {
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
            val content = "BT /F1 22 Tf 60 760 Td 30 TL\n" + lines.joinToString("\n") { "($it) Tj T*" } + "\nET"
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
