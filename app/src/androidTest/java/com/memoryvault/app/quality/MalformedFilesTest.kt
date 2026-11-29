package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.PdfFixtures
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Files that are damaged, hostile or just odd must end in READY or in ERROR with a message the person can read, in
 * reasonable time and without taking the app down. Each file goes through the real processing service (text
 * recognition, the PDF reader, chunking, embedding) on this phone.
 *
 *   adb shell am instrument -w -e class com.memoryvault.app.quality.MalformedFilesTest \
 *     com.memoryvault.app.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class MalformedFilesTest {

    private class Case(val name: String, val mime: String, val type: MemoryType, val bytes: () -> ByteArray)

    private val cases = listOf(
        Case("truncated.pdf", "application/pdf", MemoryType.PDF) {
            val whole = PdfFixtures.simple(listOf("Electricity bill", "Amount due Rs 1,284.50"))
            whole.copyOf(whole.size / 2)
        },
        Case("password_protected.pdf", "application/pdf", MemoryType.PDF) {
            InstrumentationRegistry.getInstrumentation().context.assets.open("malformed/password_protected.pdf").use { it.readBytes() }
        },
        Case("ten_thousand_pages.pdf", "application/pdf", MemoryType.PDF) {
            PdfFixtures.simple(*Array(10_000) { listOf("Page ${it + 1}") })
        },
        Case("huge_declared_image.png", "image/png", MemoryType.IMAGE) { pngDeclaring(60_000, 60_000) },
        Case("zero_bytes.txt", "text/plain", MemoryType.TEXT) { ByteArray(0) },
        Case("zero_bytes.pdf", "application/pdf", MemoryType.PDF) { ByteArray(0) },
        Case("zero_bytes.png", "image/png", MemoryType.IMAGE) { ByteArray(0) },
        Case("not_utf8.txt", "text/plain", MemoryType.TEXT) {
            // Latin-1 and GBK bytes, a lone surrogate-like sequence and a NUL: nothing here is valid UTF-8.
            byteArrayOf(0x52, 0x73, 0xA0.toByte(), 0x31, 0x2C, 0x32, 0x38, 0x34, 0x00, 0xFF.toByte(), 0xFE.toByte(), 0xC3.toByte(), 0x28, 0xB0.toByte(), 0xA1.toByte()) + "\nbill due 5 December".toByteArray()
        },
        Case("zip_named_pdf.pdf", "application/pdf", MemoryType.PDF) { zip() },
        Case("random_named_png.png", "image/png", MemoryType.IMAGE) { ByteArray(4096) { (it * 131 + 7).toByte() } },
        Case("pdf_header_only.pdf", "application/pdf", MemoryType.PDF) { "%PDF-1.7\n".toByteArray() },
        Case("very_long_line.txt", "text/plain", MemoryType.TEXT) { ByteArray(2_000_000) { 'a'.code.toByte() } },
    )

    @Test
    fun everyOddFileEndsInReadyOrAReadableError() = runBlocking {
        val allowedErrors = UserMessage.values().map { it.name }.toSet()
        val problems = ArrayList<String>()
        for (case in cases) {
            val started = System.currentTimeMillis()
            val outcome = try {
                withTimeout(TIME_LIMIT_MILLIS) { harness.addRaw(case.name, case.bytes(), case.mime, case.type) }
            } catch (e: Exception) {
                problems.add("${case.name}: did not finish ($e)")
                continue
            }
            val seconds = (System.currentTimeMillis() - started) / 1000.0
            val ok = outcome.status == MemoryStatus.READY || (outcome.status == MemoryStatus.ERROR && outcome.errorMessage in allowedErrors)
            Log.i("MALFORMED", "${case.name}: ${outcome.status} ${outcome.errorMessage} in ${"%.1f".format(seconds)} s")
            if (!ok) problems.add("${case.name}: ${outcome.status} with message '${outcome.errorMessage}'")
        }
        assertTrue("files that did not end well: $problems", problems.isEmpty())
    }

    @Test
    fun aPasswordProtectedPdfSaysSo() = runBlocking {
        val outcome = harness.addRaw("locked.pdf", cases.first { it.name == "password_protected.pdf" }.bytes(), "application/pdf", MemoryType.PDF)
        assertTrue("status ${outcome.status}", outcome.status == MemoryStatus.ERROR)
        assertTrue("message ${outcome.errorMessage}", outcome.errorMessage == UserMessage.PDF_PASSWORD_PROTECTED.name)
    }

    private fun zip(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("readme.txt"))
            zip.write("this is not a pdf".toByteArray())
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    /** A PNG whose header says [width] x [height] pixels but whose pixel data stops almost at once. */
    private fun pngDeclaring(width: Int, height: Int): ByteArray {
        fun chunk(type: String, data: ByteArray): ByteArray {
            val body = type.toByteArray(Charsets.US_ASCII) + data
            val crc = CRC32().apply { update(body) }.value.toInt()
            fun int(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
            return int(data.size) + body + int(crc)
        }
        fun int(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
        val header = int(width) + int(height) + byteArrayOf(8, 2, 0, 0, 0) // 8 bits, RGB
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        return signature + chunk("IHDR", header) + chunk("IDAT", byteArrayOf(0x78, 0x9C.toByte(), 0x03, 0x00, 0x00, 0x00, 0x00, 0x01)) + chunk("IEND", ByteArray(0))
    }

    companion object {
        /** A file must not keep the person waiting longer than this. */
        const val TIME_LIMIT_MILLIS = 120_000L

        lateinit var harness: QualityHarness

        @JvmStatic
        @BeforeClass
        fun build() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            harness = runBlocking { QualityHarness.create(context, emptyList()) }
            File(context.cacheDir, "quality").mkdirs()
        }
    }
}
