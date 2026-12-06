package com.memoryvault.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.common.date.DateAnnotator
import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.date.IcuRelativeDates
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.MemoryEntity
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import com.memoryvault.app.ml.ocr.OcrService
import com.memoryvault.app.ml.ocr.PdfTextExtractor
import com.memoryvault.app.ml.rag.ChunkKeywordSearch
import com.memoryvault.app.ml.rag.EmbeddingService
import com.memoryvault.app.ml.rag.PromptBuilder
import com.memoryvault.app.ml.rag.RetrievalPipeline
import com.memoryvault.app.ml.vector.VectorStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import kotlin.math.sqrt

/**
 * Runs on a device or emulator against the real on-device engines: ML Kit text recognition,
 * Android's PDF renderer and the bundled MediaPipe embedder. Unit tests cannot cover these.
 */
@RunWith(AndroidJUnit4::class)
class DeviceMlTest {

    private lateinit var context: Context
    private lateinit var ocr: OcrService
    private lateinit var embedder: TextEmbedderEngine

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        ocr = OcrService(context)
        embedder = TextEmbedderEngine(context)
    }

    // ---- text recognition ----

    private fun textBitmap(vararg lines: String): Bitmap {
        val bitmap = Bitmap.createBitmap(1200, 150 + lines.size * 90, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply {
            color = Color.BLACK
            textSize = 56f
            isAntiAlias = true
        }
        lines.forEachIndexed { i, line -> canvas.drawText(line, 40f, 100f + i * 90f, paint) }
        return bitmap
    }

    @Test
    fun recognisesPrintedText() = runBlocking {
        val text = ocr.recognizeText(textBitmap("ELECTRICITY BILL", "Amount due: Rs 1284.50"))
        assertTrue(text, text.contains("ELECTRICITY", ignoreCase = true))
        assertTrue(text, text.contains("1284"))
    }

    @Test
    fun aBlankImageGivesNoText() = runBlocking {
        val blank = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        assertEquals("", ocr.recognizeText(blank).trim())
    }

    @Test
    fun recognisesTextInEncodedBytes() = runBlocking {
        val bytes = java.io.ByteArrayOutputStream().also { textBitmap("Hotel Lakeview").compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        assertTrue(ocr.recognizeText(bytes).contains("Lakeview", ignoreCase = true))
    }

    @Test
    fun garbageBytesGiveNoText() = runBlocking {
        val failure = runCatching { ocr.recognizeText(ByteArray(500) { it.toByte() }) }.exceptionOrNull()
        assertTrue(failure is com.memoryvault.app.core.common.error.UserFacingException)
    }

    // ---- PDF ----

    @Test
    fun readsEveryPageOfAPdf() = runBlocking {
        val pdf = PdfFixtures.simple(
            listOf("Axis Bank Account Statement", "Closing balance: Rs 48250"),
            listOf("Credit card payment due on 20 October 2026"),
        )
        val text = PdfTextExtractor(context, ocr).extract(pdf)
        assertTrue(text, text.contains("Closing balance", ignoreCase = true))
        assertTrue(text, text.contains("20 October", ignoreCase = true))
    }

    @Test
    fun aCorruptPdfIsReportedNotCrashed() = runBlocking {
        val result = runCatching { PdfTextExtractor(context, ocr).extract(ByteArray(300) { 7 }) }
        assertTrue(result.exceptionOrNull() is com.memoryvault.app.core.common.error.UserFacingException)
    }

    @Test
    fun anEmptyPdfFileGivesNoText() = runBlocking {
        assertEquals("", PdfTextExtractor(context, ocr).extract(ByteArray(0)))
    }

    // ---- embeddings ----

    private fun cosine(a: FloatArray, b: FloatArray) = a.indices.sumOf { (a[it] * b[it]).toDouble() }

    @Test
    fun embeddingsAreUnitVectorsOfTheExpectedSize() {
        val v = embedder.embed("Aman is my friend from college")!!
        assertEquals(100, v.size)
        assertEquals(1.0, sqrt(v.sumOf { (it * it).toDouble() }), 1e-3)
    }

    @Test
    fun relatedSentencesAreCloserThanUnrelatedOnes() {
        val base = embedder.embed("Where did I put my car keys?")!!
        val related = embedder.embed("My car keys are in the blue drawer")!!
        val unrelated = embedder.embed("The electricity bill is due on Monday")!!
        assertTrue(cosine(base, related) > cosine(base, unrelated))
    }

    @Test
    fun emptyAndHugeTextDoNotCrash() {
        embedder.embed("")
        embedder.embed("word ".repeat(20_000))
    }

    @Test
    fun nonLatinTextEmbeds() {
        assertTrue(embedder.embed("बिजली का बिल जमा करना है") != null)
    }

    // ---- the whole search path with the real embedder ----

    @Test
    fun searchFindsTheRightItemEvenWithoutSharedWords() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, MemoryVaultDatabase::class.java).build()
        try {
            val embeddings = EmbeddingService(embedder)
            val store = VectorStore(embeddings, db.chunkDao())
            val locales = listOf(Locale.ENGLISH)
            val dates = IcuRelativeDates(locales)
            val resolver = DateResolver(dates, locales)
            val pipeline = RetrievalPipeline(
                store, db.memoryDao(), db.chunkDao(), ChunkKeywordSearch(db.chunkDao(), db.memoryDao()),
                PromptBuilder(DateAnnotator(resolver, dates)), resolver, com.memoryvault.app.ml.rag.NoQueryExpansion,
                com.memoryvault.app.ml.rag.VocabularyIndex(db.chunkDao()),
            )
            val now = System.currentTimeMillis()
            val items = listOf(
                "bill" to "Electricity bill. Sunrise Power Company. Amount due Rs 1,284.50. Due date 12 October",
                "hotel" to "Hotel Lakeview booking confirmation. Check-in 3 November. Two nights. Total 9,600 rupees.",
                "friend" to "Aman is my friend from college. He lives in Pune and works at a bakery.",
                "policy" to "Health insurance policy HDFC-7788. Annual premium Rs 14,200 is due on 30 November.",
            )
            for ((id, text) in items) {
                db.memoryDao().insertMemory(
                    MemoryEntity(
                        id = id, filename = "$id.txt", title = id, uploadDate = now, modifiedDate = now,
                        mimeType = "text/plain", size = 1, tags = "", userNote = "", ocrText = "", extractedText = text,
                        chunkIds = "", localPath = "", status = "READY", type = "TEXT", errorMessage = "",
                        sourceUri = "", capturedDate = now,
                    ),
                )
                db.chunkDao().insertChunks(listOf(ChunkEntity("c-$id", text, id, 0, null)))
                store.insert("c-$id", id, text, embeddings.embed(text))
            }

            fun top(question: String) = runBlocking { pipeline.retrieve(question).chunks.firstOrNull()?.fileId }

            // shares words with the text
            assertEquals("policy", top("when is my insurance premium due"))
            // no word in common with the text: only the meaning connects them
            assertEquals("hotel", top("where did I stay on my trip"))
            assertEquals("friend", top("who do I know in Pune"))
            assertEquals("bill", top("how much do I owe for power"))
        } finally {
            db.close()
        }
    }
}
