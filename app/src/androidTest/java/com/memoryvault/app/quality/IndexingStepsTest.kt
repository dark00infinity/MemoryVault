package com.memoryvault.app.quality

import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.util.Log
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.repository.MemoryRepositoryImpl
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.core.data.room.toEntity
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.di.DatabaseModule
import com.memoryvault.app.ml.embedding.LiteRtEmbeddingBackend
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import com.memoryvault.app.ml.ocr.OcrService
import com.memoryvault.app.ml.rag.Chunker
import com.memoryvault.app.ml.rag.EmbeddingService
import com.memoryvault.app.ml.vector.VectorStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Which step of indexing freezes the phone. One step per run (scripts/index_steps.sh runs them in turn and counts restarts):
 *
 *   -e step ocr       text recognition only; keeps each picture's text in files/ocr_texts for the steps below
 *   -e step embedcpu  embedding of that text on the CPU, as the app does
 *   -e step embedgpu  the same on the GPU (not something the app does; it is here to compare)
 *   -e step db        writes only: items, chunks and made-up vectors into an encrypted database file, as the app writes them
 *   -e step files     no app code: write, sync and delete a file the size of a photo
 *
 * -e items N, default 300. Progress goes to files/index_step_<step>.txt, forced to disk every 10 items, because a restart
 * loses whatever is still in the phone's write cache. Pictures come from files/real and never enter the repository.
 */
@RunWith(AndroidJUnit4::class)
class IndexingStepsTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val arguments get() = InstrumentationRegistry.getArguments()
    private val texts get() = File(context.filesDir, "ocr_texts").apply { mkdirs() }

    private lateinit var report: FileOutputStream
    private var started = 0L

    private fun say(line: String) {
        Log.i("INDEXSTEP", line)
        report.write((line + "\n").toByteArray())
        report.flush()
        report.fd.sync()
    }

    private fun state(): String {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temperature = (status?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val available = File("/proc/meminfo").readLines().firstOrNull { it.startsWith("MemAvailable") }
            ?.filter(Char::isDigit)?.toLongOrNull()?.div(1024)
        return "${temperature}C, $available MB free, GPU ${GpuBusy.now()}%"
    }

    private fun tick(done: Int, total: Int) {
        if (done % 10 == 0 || done == total) say("$done of $total in ${(System.currentTimeMillis() - started) / 1000} s, ${state()}")
    }

    @Test
    fun oneStep() = runBlocking {
        val step = arguments.getString("step") ?: "ocr"
        val items = arguments.getString("items")?.toIntOrNull() ?: 300
        report = FileOutputStream(File(context.filesDir, "index_step_$step.txt"))
        started = System.currentTimeMillis()
        say("START $step, $items items, ${state()}")
        when (step) {
            "ocr" -> recognise(items)
            "embedcpu" -> embed(items, gpu = false)
            "embedgpu" -> embed(items, gpu = true)
            "db" -> write(items)
            "files" -> churnFiles(items)
            else -> error("unknown step $step")
        }
        say("END $step, $items items in ${(System.currentTimeMillis() - started) / 1000} s, ${state()}")
        report.close()
    }

    /** No app code at all: writes a file the size of a photo, forces it to disk and deletes it, over and over. */
    private fun churnFiles(items: Int) {
        val folder = File(context.cacheDir, "churn").apply { mkdirs() }
        val bytes = ByteArray(300 * 1024) { it.toByte() }
        for (i in 0 until items) {
            val file = File(folder, "item_$i.bin")
            FileOutputStream(file).use {
                it.write(bytes)
                it.fd.sync()
            }
            file.delete()
            tick(i + 1, items)
        }
    }

    private suspend fun recognise(items: Int) {
        val pictures = File(context.filesDir, "real").listFiles { f -> f.extension == "jpg" }.orEmpty().sortedBy { it.name }
        assumeTrue("no pictures in files/real", pictures.isNotEmpty())
        val ocr = OcrService(context)
        for (i in 0 until items) {
            val picture = pictures[i % pictures.size]
            File(texts, picture.name + ".txt").writeText(ocr.recognizeText(picture.readBytes()))
            tick(i + 1, items)
        }
    }

    /** The text of the pictures read so far, or the test corpus when the recognition step has not left any. */
    private fun savedTexts(): List<String> {
        val saved = texts.listFiles().orEmpty().sortedBy { it.name }.map { it.readText() }.filter { it.isNotBlank() }
        return saved.ifEmpty { Corpus.docs.map { it.lines.joinToString("\n") } }
    }

    private suspend fun embed(items: Int, gpu: Boolean) {
        LiteRtEmbeddingBackend.useGpuForTest = gpu
        arguments.getString("threads")?.let { LiteRtEmbeddingBackend.cpuThreads = it.toIntOrNull() }
        val saved = savedTexts()
        val engine = TextEmbedderEngine(context)
        engine.useModel(File(context.filesDir, "models/embeddinggemma-2-text-270m.litertlm"))
        val embeddings = EmbeddingService(engine)
        assertNotNull("the ${if (gpu) "GPU" else "CPU"} engine could not make a vector", engine.embed("probe"))
        say("engine ready after ${(System.currentTimeMillis() - started) / 1000} s")
        val chunker = Chunker()
        var chunks = 0
        for (i in 0 until items) {
            val pieces = chunker.chunk(saved[i % saved.size], "item_$i")
            if (pieces.isNotEmpty()) embeddings.embedLabelled(pieces.map { "item $i. ${it.text}" })
            chunks += pieces.size
            tick(i + 1, items)
        }
        say("$chunks chunks embedded")
    }

    private suspend fun write(items: Int) {
        val name = "index_step.db"
        context.deleteDatabase(name)
        val db: MemoryVaultDatabase = DatabaseModule.build(context, name)
        try {
            val store = VectorStore(EmbeddingService(TextEmbedderEngine(context)), db.chunkDao())
            val storage = object : FileStorageRepository {
                override suspend fun copyUriToInternal(uri: Uri, filename: String) = error("unused")
                override suspend fun readFile(path: String) = File(path).readBytes()
                override suspend fun deleteFile(path: String) { File(path).delete() }
                override suspend fun getStorageUsed() = 0L
                override fun getFilesDir() = context.filesDir.absolutePath
            }
            val repository = MemoryRepositoryImpl(db, db.memoryDao(), db.chunkDao(), store, storage)
            val saved = savedTexts()
            val chunker = Chunker()
            val vector = FloatArray(768) { (it % 17) / 17f }
            for (i in 0 until items) {
                val id = "item_$i"
                val now = System.currentTimeMillis()
                val memory = MemoryItem(
                    id = id, filename = "$id.jpg", title = id, uploadDate = now, modifiedDate = now, mimeType = "image/jpeg", size = 1,
                    userNote = "", localPath = "", status = MemoryStatus.PROCESSING, type = MemoryType.IMAGE, capturedDate = now,
                )
                repository.insertMemory(memory)
                val text = saved[i % saved.size]
                val pieces = chunker.chunk(text, id)
                db.withTransaction {
                    db.chunkDao().insertChunks(pieces.map { it.toEntity() })
                    pieces.forEach { store.insert(it.id, id, it.text, vector, "test", indexNow = false) }
                    repository.updateMemory(memory.copy(status = MemoryStatus.READY, ocrText = text, chunkIds = pieces.map { it.id }))
                }
                tick(i + 1, items)
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
