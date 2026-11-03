package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Quality check in English over a realistic collection of 20 items (bills, PDFs, photos with
 * notes, text files) and about 90 questions. Retrieval is measured on its own and, when the model
 * is on the device, so are the final answers. Results are written to the log (tag QUALITY) and to
 * quality_report.txt in the app's files folder.
 */
@RunWith(AndroidJUnit4::class)
class EnglishQualityTest {

    private val report = StringBuilder()
    private val outcomes by lazy { OutcomeLog.forSet("english", harness.context) }

    private fun say(line: String) {
        Log.i("QUALITY", line)
        report.appendLine(line)
        // Also written as it goes, so a run that is cut short still leaves its results behind.
        runCatching { File(harness.context.filesDir, "quality_live.txt").appendText(line + "\n") }
    }

    private fun saveReport(name: String) {
        runCatching { File(harness.context.filesDir, name).writeText(report.toString()) }
    }

    private fun selected(): List<Case> {
        val wanted = InstrumentationRegistry.getArguments().getString("categories")?.split(',')?.map { it.trim() }
        return Corpus.cases.filter { wanted == null || it.category in wanted }
    }

    @Test
    fun retrievalFindsTheRightItem() = runBlocking {
        var total = 0
        var inTopFive = 0
        var first = 0
        val misses = ArrayList<String>()
        for (case in selected().filter { it.docs.isNotEmpty() }) {
            val result = harness.pipeline.retrieve(case.question.trim())
            val files = result.chunks.map { it.fileId }
            total++
            val hit = files.indexOfFirst { it in case.docs }
            if (hit >= 0) inTopFive++
            if (hit == 0) first++
            if (hit < 0) misses.add("[${case.category}] ${case.question.trim()}  expected ${case.docs}, got $files")
            say("${if (hit == 0) "TOP1" else if (hit > 0) "TOP5" else "MISS"}  [${case.category}] ${case.question.trim()}" +
                if (hit == 0) "" else "  -> $files")
        }
        say("")
        say("RETRIEVAL: $inTopFive/$total in the top five (${100 * inTopFive / total}%), $first/$total ranked first (${100 * first / total}%)")
        misses.forEach { say("MISS $it") }
        saveReport("quality_retrieval.txt")
        assertTrue("retrieval found only $inTopFive of $total", inTopFive >= total * 0.95)
    }

    /** Times retrieval, time to the first word, and the whole answer for -e explain "q1|q2|...". */
    @Test
    fun timingBreakdown() = runBlocking {
        val questions = InstrumentationRegistry.getArguments().getString("explain")?.split('|')
        assumeTrue(questions != null && harness.modelAvailable)
        harness.llm.ensureModelLoaded()
        for (question in questions!!) {
            val t0 = System.currentTimeMillis()
            val retrieval = harness.pipeline.retrieve(question.trim())
            val t1 = System.currentTimeMillis()
            var firstWord = -1L
            val text = StringBuilder()
            harness.llm.generateStream(com.memoryvault.app.ml.rag.AnswerRequest(retrieval.augmentedPrompt, question.trim(), retrieval.chunks, retrieval.listing)).collect {
                if (firstWord < 0) firstWord = System.currentTimeMillis()
                text.append(it)
            }
            val t2 = System.currentTimeMillis()
            say("TIMING|${question.trim()}|promptChars=${retrieval.augmentedPrompt.length}|retrieve=${t1 - t0}ms|firstWord=${if (firstWord < 0) -1 else firstWord - t1}ms|total=${t2 - t1}ms|answerChars=${text.length}|${text.toString().replace('\n', ' ').take(260)}")
        }
    }

    /** Shows how each search signal ranks one question, for tuning: pass -e explain "your question". */
    @Test
    fun explainOneQuestion() = runBlocking {
        val question = InstrumentationRegistry.getArguments().getString("explain")
        org.junit.Assume.assumeTrue(question != null)
        question!!
        say("QUESTION: $question")
        val dense = harness.store.search(question, topK = 20)
        say("DENSE:   " + dense.joinToString { "${it.fileId}=${"%.3f".format(it.score)}" })
        val words = com.memoryvault.app.core.common.text.WordTokenizer.words(question).map { it.text }
        val keyword = harness.keywordSearch.search(words)
        say("KEYWORDS: " + keyword.keywords.joinToString { "${it.word}=${"%.2f".format(it.weight)}" })
        say("KEYWORD HITS: " + keyword.chunks.joinToString { it.fileId })
        val result = harness.pipeline.retrieve(question)
        say("CONTEXT: " + result.chunks.joinToString { it.fileId })
        result.augmentedPrompt.lines().forEach { say("PROMPT| $it") }
        saveReport("quality_explain.txt")
    }

    @Test
    fun answersAreCorrect() = runBlocking {
        assumeTrue("model not downloaded on this device", harness.modelAvailable)
        var total = 0
        var passed = 0
        val byCategory = LinkedHashMap<String, IntArray>()
        val failures = ArrayList<String>()
        for (case in selected()) {
            val started = System.currentTimeMillis()
            val (retrieval, answer) = harness.answer(case.question)
            val problems = QualityHarness.judge(case, answer, harness.llm.notFoundMessage)
            outcomes.record(case, problems.isEmpty(), answer, retrieval.sources.map { it.filename }, problems, evidence = retrieval.evidence)
            val seconds = (System.currentTimeMillis() - started) / 1000
            total++
            val counts = byCategory.getOrPut(case.category) { IntArray(2) }
            counts[1]++
            if (problems.isEmpty()) {
                passed++
                counts[0]++
            } else {
                failures.add("[${case.category}] ${case.question.trim()}\n      answer: ${answer.trim().replace('\n', ' ')}\n      problems: $problems\n      sources: ${retrieval.sources.map { it.filename }}")
            }
            say("${if (problems.isEmpty()) "PASS" else "FAIL"} (${seconds}s) [${case.category}] ${case.question.trim()}\n      -> ${answer.trim().replace('\n', ' ')}")
        }
        say("")
        byCategory.forEach { (category, counts) -> say("CATEGORY $category: ${counts[0]}/${counts[1]}") }
        say(outcomes.mustPassSummary())
        say("ANSWERS: $passed/$total correct (${100 * passed / total}%)")
        failures.forEach { say("FAILED $it") }
        saveReport("quality_answers.txt")
        assertTrue("only $passed of $total answers were correct", passed >= total * 0.9)
    }

    companion object {
        lateinit var harness: QualityHarness

        @JvmStatic
        @BeforeClass
        fun buildCollection() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            harness = runBlocking { QualityHarness.create(context) }
        }
    }
}
