package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Calendar

/**
 * The owner's own screenshots as the vault, and questions about them with the answers read off the pictures. Nothing personal
 * is in the repository: the pictures (files/real/\*.jpg) and the questions (files/real/questions.tsv: kind A or N, question,
 * right answers split by |) are pushed to the lab app by hand, and the outcomes stay on the phone until pulled to a folder
 * outside the repository. N is a question the pictures do not answer: the app must refuse. The vault is in memory.
 */
@RunWith(AndroidJUnit4::class)
class RealScreensTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** The day in a name such as Screenshot_20260505_212211_GPay.jpg, as the time the item was saved. */
    private fun savedAt(file: File): Long {
        val day = Regex("""_(\d{4})(\d{2})(\d{2})_""").find(file.name) ?: return file.lastModified()
        val (year, month, date) = day.destructured
        return Calendar.getInstance().apply { set(year.toInt(), month.toInt() - 1, date.toInt(), 12, 0, 0) }.timeInMillis
    }

    @Test
    fun answersAboutRealScreenshots() = runBlocking {
        val folder = File(context.filesDir, "real")
        val questions = File(folder, "questions.tsv")
        assumeTrue("no screenshots pushed to ${folder.path}", questions.exists())
        val harness = QualityHarness.create(context, emptyList())
        assumeTrue("model not downloaded on this device", harness.modelAvailable)
        val pictures = folder.listFiles { f -> f.extension == "jpg" }.orEmpty().sortedBy { it.name }
        val started = System.currentTimeMillis()
        pictures.forEach { harness.addImage(it, savedAt(it)) }
        Log.i("QUALITY", "read ${pictures.size} screenshots in ${(System.currentTimeMillis() - started) / 1000} s")
        val outcomes = OutcomeLog.forSet("real", context)
        var right = 0
        var all = 0
        for (line in questions.readLines().filter { it.isNotBlank() }) {
            val cells = line.split('\t')
            val refuse = cells[0] == "N"
            val case = Case(cells[1], if (refuse) "refuse" else "answer", any = cells.getOrElse(2) { "" }.split('|').filter { it.isNotBlank() }, notFound = refuse)
            val (retrieval, answer) = harness.answer(case.question)
            val problems = QualityHarness.judge(case, answer, harness.llm.notFoundMessage)
            outcomes.record(case, problems.isEmpty(), answer, retrieval.sources.map { it.filename }, problems, evidence = retrieval.evidence)
            all++
            if (problems.isEmpty()) right++
        }
        Log.i("QUALITY", "real screenshots: $right of $all")
        assertTrue("no question was asked", all > 0)
    }
}
