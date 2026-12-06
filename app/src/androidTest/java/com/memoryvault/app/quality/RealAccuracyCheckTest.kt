package com.memoryvault.app.quality

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.common.date.DateAnnotator
import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.date.IcuRelativeDates
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.data.repository.MemoryRepositoryImpl
import com.memoryvault.app.core.data.repository.ModelRepositoryImpl
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryOrigin
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.feature_upload.CaptureDates
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import com.memoryvault.app.ml.ocr.OcrService
import com.memoryvault.app.ml.ocr.PdfTextExtractor
import com.memoryvault.app.ml.rag.ChunkKeywordSearch
import com.memoryvault.app.ml.rag.Chunker
import com.memoryvault.app.ml.rag.EmbeddingService
import com.memoryvault.app.ml.rag.LlmService
import com.memoryvault.app.ml.rag.PromptBuilder
import com.memoryvault.app.ml.rag.RetrievalPipeline
import com.memoryvault.app.ml.rag.VocabularyIndex
import com.memoryvault.app.ml.storage.ChunkDateIndexer
import com.memoryvault.app.ml.storage.FileProcessingService
import com.memoryvault.app.ml.storage.IndexingPacer
import com.memoryvault.app.ml.vector.VectorStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/**
 * End-to-end on-device accuracy verification against staged real screenshots and photos in `files/lab_check`
 * using an isolated in-memory Room database (never touching any production vault).
 */
@RunWith(AndroidJUnit4::class)
class RealAccuracyCheckTest {

    private lateinit var context: Context
    private lateinit var db: MemoryVaultDatabase
    private lateinit var embedder: TextEmbedderEngine
    private lateinit var llm: LlmService

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, MemoryVaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        runBlocking {
            if (::llm.isInitialized) llm.unloadModel()
        }
        if (::embedder.isInitialized) embedder.useModel(null)
        if (::db.isInitialized) db.close()
    }

    @Test
    fun verifyRealScreenshotsAndPhotosEndToEnd() = runBlocking {
        val labDir = File(context.filesDir, "lab_check")
        val modelsDir = File(context.filesDir, "models")
        val embedModel = File(modelsDir, "embeddinggemma-2-text-270m.litertlm")
        val qaModel = File(modelsDir, "gemma-4-e2b-it-gpu-litertlm.litertlm").takeIf { it.exists() }
            ?: File(modelsDir, "gemma-4-e2b-it-litertlm.litertlm")

        val files = labDir.listFiles { f -> f.isFile }?.sortedBy { it.name }.orEmpty()
        assumeTrue("Staged real test files missing in ${labDir.absolutePath}", files.isNotEmpty())
        assumeTrue("Embedding model missing in ${embedModel.absolutePath}", embedModel.exists())
        assumeTrue("QA model missing in ${qaModel.absolutePath}", qaModel.exists())

        val storage = object : FileStorageRepository {
            override suspend fun copyUriToInternal(uri: Uri, filename: String): String = uri.path ?: ""
            override suspend fun readFile(path: String): ByteArray = File(path).readBytes()
            override suspend fun deleteFile(path: String) {}
            override suspend fun getStorageUsed(): Long = 0L
            override fun getFilesDir(): String = labDir.absolutePath
        }
        val repo = MemoryRepositoryImpl(db, db.memoryDao(), db.chunkDao(), VectorStore(EmbeddingService(TextEmbedderEngine(context)), db.chunkDao()), storage)

        embedder = TextEmbedderEngine(context).apply { useModel(embedModel) }
        val embeddings = EmbeddingService(embedder)
        val vectors = VectorStore(embeddings, db.chunkDao())
        val ocr = OcrService(context)
        val pdf = PdfTextExtractor(context, ocr)
        val locales = listOf(Locale.ENGLISH)
        val relativeDates = IcuRelativeDates(locales)
        val resolver = DateResolver(relativeDates, locales)
        llm = LlmService(context, ModelRepositoryImpl(db.modelDao()), SettingsDataStore(context))

        val processor = FileProcessingService(
            context = context,
            database = db,
            memoryRepository = repo,
            fileStorageRepository = storage,
            chunkDao = db.chunkDao(),
            ocrService = ocr,
            pdfTextExtractor = pdf,
            chunker = Chunker(),
            embeddingService = embeddings,
            vectorStore = vectors,
            chunkDates = ChunkDateIndexer(resolver, db.chunkDao()),
            pacer = IndexingPacer(pauseMillis = 0),
            imageCaptioner = llm,
        )

        val report = StringBuilder()
        for ((index, file) in files.withIndex()) {
            val capturedAt = CaptureDates.filenameTimestamp(file.name) ?: file.lastModified()
            val id = "lab-$index"
            repo.insertMemory(
                MemoryItem(
                    id = id,
                    filename = file.name,
                    title = file.name,
                    uploadDate = capturedAt,
                    modifiedDate = capturedAt,
                    capturedDate = capturedAt,
                    mimeType = "image/jpeg",
                    size = file.length(),
                    localPath = file.absolutePath,
                    status = MemoryStatus.PROCESSING,
                    type = MemoryType.IMAGE,
                    origin = MemoryOrigin.AUTO_IMPORTED,
                ),
            )
            processor.processFile(id)
            val processed = repo.getMemoryById(id)!!
            val msg = "INGEST ${file.name} captured=$capturedAt ocrLen=${processed.ocrText.length} captionLen=${processed.extractedText.length}\n" +
                "  OCR: ${processed.ocrText.take(200).replace("\n", " | ")}\n" +
                "  CAPTION: ${processed.extractedText}"
            Log.i(TAG, msg)
            report.appendLine(msg)
        }

        // Gallery photos should have non-empty Gemma 4 E2B visual captions indexed.
        val allProcessed = db.memoryDao().getAllMemories().first()
        val galleryItems = files.filter { it.name.contains("_Gallery") }
        for (g in galleryItems) {
            val saved = allProcessed.first { it.filename == g.name }
            assertTrue("Expected Gemma 4 vision caption for ${g.name}, got '${saved.extractedText}'", saved.extractedText.isNotBlank())
        }

        assertTrue("Failed to load QA model ${qaModel.name}", llm.loadModel(qaModel.absolutePath))

        val pipeline = RetrievalPipeline(
            vectors,
            db.memoryDao(),
            db.chunkDao(),
            ChunkKeywordSearch(db.chunkDao(), db.memoryDao()),
            PromptBuilder(DateAnnotator(resolver, relativeDates)),
            resolver,
            llm,
            VocabularyIndex(db.chunkDao()),
        )

        suspend fun ask(q: String): Pair<List<String>, String> {
            val res = pipeline.retrieve(q)
            val srcNames = res.sources.map { it.filename }
            val ans = llm.generateStream(
                com.memoryvault.app.ml.rag.AnswerRequest(
                    prompt = res.augmentedPrompt,
                    question = q,
                    evidence = res.evidence,
                    chunks = res.chunks,
                    listing = res.listing,
                    several = res.several,
                    itemNames = res.itemNames,
                    focusWords = res.highlightWords,
                ),
            ).toList().joinToString("")
            val line = "Q: $q\n  SOURCES: $srcNames\n  ANSWER: $ans"
            Log.i(TAG, line)
            report.appendLine(line)
            return srcNames to ans
        }

        val (lastSources, lastAnswer) = ask("let me know my last train booked")
        assertTrue("Expected latest IRCTC ticket (20261023 or 20260730) first, got $lastSources", lastSources.firstOrNull()?.startsWith("Screenshot_2026") == true)
        assertFalse("Latest train should not return not-found: $lastAnswer", lastAnswer.contains("couldn't find", ignoreCase = true))

        val (augSources, augAnswer) = ask("What is the PNR of my Chandigarh to New Delhi train on 3 August 2026?")
        assertTrue("Expected 20260730 IRCTC ticket in sources $augSources", augSources.any { it.contains("20260730") })
        assertTrue("Expected PNR 2622182317 in answer: $augAnswer", augAnswer.contains("2622182317"))

        val (uberSources, uberAnswer) = ask("What is the price of Go Intercity to Aurevelle Kastura on Uber?")
        assertTrue("Expected Uber screenshot in $uberSources", uberSources.any { it.contains("Uber") })
        val compactUber = uberAnswer.replace(",", "")
        assertTrue("Expected 4608.40 in Uber answer: $uberAnswer", compactUber.contains("4608.40"))

        val (photoSources, photoAnswer) = ask("What am I wearing or doing in my gallery photo?")
        assertTrue("Expected a Gallery photo in $photoSources", photoSources.any { it.contains("Gallery") })
        assertFalse("Photo Q&A should answer from visual caption: $photoAnswer", photoAnswer.contains("couldn't find", ignoreCase = true))

        File(context.filesDir, "lab_accuracy_report.txt").writeText(report.toString())
        assertEquals(files.size, db.memoryDao().countMemories())
    }

    private companion object {
        const val TAG = "REAL_CHECK"
    }
}
