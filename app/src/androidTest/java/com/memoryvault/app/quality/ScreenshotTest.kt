package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Real screenshots saved as items, then real questions asked. Screenshots are read from files/shots and the questions
 * from files/questions.txt (one per line) in the app's folder; the answer and what was retrieved are logged under SHOTS.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTest {

    @Test
    fun askQuestionsOverRealScreenshots() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val harness = QualityHarness.create(context, emptyList())
        val format = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        val files = File(context.filesDir, "shots").listFiles().orEmpty().sortedBy { it.name }
        for (file in files) {
            val stamp = Regex("[0-9]{8}_[0-9]{6}").find(file.name)?.value
            val saved = stamp?.let { runCatching { format.parse(it)?.time }.getOrNull() } ?: file.lastModified()
            harness.addImage(file, saved)
        }
        val db = harness.db
        for (memory in db.memoryDao().getAllMemories().first()) {
            val text = db.chunkDao().getChunksForFile(memory.id).joinToString(" ") { it.text }.replace('\n', ' ')
            Log.i("SHOTS", "OCR ${memory.filename}: ${text.take(400)}")
        }
        val questions = File(context.filesDir, "questions.txt").takeIf { it.exists() }?.readLines().orEmpty().filter { it.isNotBlank() }
        for (question in questions) {
            val start = System.currentTimeMillis()
            val (retrieval, answer) = harness.answer(question)
            val seconds = (System.currentTimeMillis() - start) / 1000
            val top = retrieval.chunks.joinToString(" | ") { "${it.fileId.substringAfter('_').take(22)}: ${it.text.replace('\n', ' ').take(60)}" }
            Log.i("SHOTS", "Q $question\n  ANSWER (${seconds}s): ${answer.trim().replace('\n', ' ')}\n  chunks=${retrieval.chunks.size} listing=${retrieval.listing != null} several=${retrieval.several} dateNote=${retrieval.dateNote}\n  top: $top")
        }
    }
}
