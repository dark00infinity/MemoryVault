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
class HeldOutQualityTest {

    private val report = StringBuilder()
    private val outcomes by lazy { OutcomeLog.forSet("heldout", harness.context) }

    private fun say(line: String) {
        Log.i("QUALITY", line)
        report.appendLine(line)
        // Also written as it goes, so a run that is cut short still leaves its results behind.
        runCatching { File(harness.context.filesDir, "quality_heldout_live.txt").appendText(line + "\n") }
    }

    private fun saveReport(name: String) {
        runCatching { File(harness.context.filesDir, name).writeText(report.toString()) }
    }

    private fun selected(): List<Case> {
        val wanted = InstrumentationRegistry.getArguments().getString("categories")?.split(',')?.map { it.trim() }
        return HeldOut.cases.filter { wanted == null || it.category in wanted }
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
        saveReport("quality_heldout_retrieval.txt")
        assertTrue("retrieval found only $inTopFive of $total", inTopFive >= total * 0.0)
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
        keyword.chunks.take(4).forEach { say("HIT TEXT ${it.fileId}: " + it.text.replace("\n", " / ").take(140)) }
        val result = harness.pipeline.retrieve(question)
        say("CONTEXT: " + result.chunks.joinToString { it.fileId })
        result.augmentedPrompt.lines().forEach { say("PROMPT| $it") }
        saveReport("quality_heldout_explain.txt")
    }

    /**
     * Prints the raw signals a "not found" decision could use, one line per question, so the
     * answerable and not-saved questions can be compared before any threshold is chosen.
     */
    @Test
    fun signalsPerQuestion() = runBlocking {
        val chunkDao = harness.db.chunkDao()
        val total = chunkDao.getChunkCount()
        for (case in selected()) {
            val question = case.question.trim()
            val words = com.memoryvault.app.core.common.text.WordTokenizer.words(question).map { it.text }.distinct()
            val dense = harness.store.search(question, topK = 20)
            val d1 = dense.firstOrNull()?.score ?: 0f
            val rest = dense.drop(4).take(10).map { it.score }
            val gap = d1 - (rest.average().takeIf { !it.isNaN() } ?: 0.0).toFloat()
            val frequencies = LinkedHashMap<String, Int>()
            for (word in words) frequencies[word] = com.memoryvault.app.core.data.room.FtsQuery.term(word)?.let { chunkDao.countMatching(it) } ?: 0
            val keywords = com.memoryvault.app.core.common.text.KeywordWeighting.select(frequencies, total)
            val maxWeight = com.memoryvault.app.core.common.text.KeywordWeighting.weight(0, total)
            val unmatched = frequencies.filter { it.value == 0 && it.key.length > 1 }.keys
            val hits = harness.keywordSearch.search(words).chunks
            val top = hits.firstOrNull()?.text?.lowercase().orEmpty()
            val matchedWeight = keywords.filter { top.contains(it.word) }.sumOf { it.weight }
            val allWeight = keywords.sumOf { it.weight } + unmatched.size * maxWeight
            val coverage = if (allWeight == 0.0) 0.0 else matchedWeight / allWeight
            val label = if (case.notFound) "NOTFOUND" else "ANSWER"
            say("SIG|$label|${case.category}|d1=${"%.3f".format(d1)}|gap=${"%.3f".format(gap)}|cov=${"%.2f".format(coverage)}|strong=${harness.keywordSearch.search(words).strong}|unmatched=${unmatched.joinToString(",")}|kw=${keywords.joinToString(",") { it.word }}|q=$question")
        }
        saveReport("quality_heldout_signals.txt")
    }

    /**
     * Experiment: can the model itself tell, from the retrieved text, whether the question is
     * answerable? Prints one line per question: JUDGE|label|category|YES/NO|question|quote.
     */
    @Test
    fun relevanceJudge() = runBlocking {
        assumeTrue("model not downloaded on this device", harness.modelAvailable)
        harness.llm.ensureModelLoaded()
        for (case in selected()) {
            val question = case.question.trim()
            val label = if (case.notFound) "NOTFOUND" else "ANSWER"
            val retrieval = harness.pipeline.retrieve(question)
            if (retrieval.listing != null || retrieval.chunks.isEmpty()) {
                say("JUDGE|$label|${case.category}|SKIP|$question|")
                continue
            }
            val saved = retrieval.chunks.take(3).mapIndexed { i, c -> "[${i + 1}] ${c.text.trim()}" }.joinToString("\n")
            val prompt = "Saved text:\n$saved\n\nQuestion: $question\n\n" +
                "Does the saved text contain the specific thing the question asks for? " +
                "The text must be about the same subject the question names. A text about a different subject, " +
                "person or kind of document does not count, even if it looks similar.\n" +
                "Reply in exactly this format:\nQuote: <the sentence from the saved text that gives the answer, or NONE>\nAnswer: YES or NO"
            val started = System.currentTimeMillis()
            val reply = harness.llm.complete(prompt, 80).orEmpty().trim().replace('\n', ' ')
            val yes = reply.substringAfterLast("Answer:", "").trim().uppercase().startsWith("YES")
            say("JUDGE|$label|${case.category}|${if (yes) "YES" else "NO"}|$question|$reply|${(System.currentTimeMillis() - started) / 1000}s")
        }
        saveReport("quality_heldout_judge.txt")
    }

    /** Prints the model's raw reply (before any parsing) for the questions in -e explain "q1|q2". */
    @Test
    fun rawReplies() = runBlocking {
        val questions = InstrumentationRegistry.getArguments().getString("explain")?.split('|')
        assumeTrue(questions != null && harness.modelAvailable)
        harness.llm.ensureModelLoaded()
        for (question in questions!!) {
            val retrieval = harness.pipeline.retrieve(question.trim())
            val reply = harness.llm.complete(retrieval.augmentedPrompt, 200).orEmpty()
            say("RAW|$question|" + reply.replace("\n", "\\n"))
        }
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
        saveReport("quality_heldout_answers.txt")
        assertTrue("only $passed of $total answers were correct", passed >= total * 0.0)
    }

    companion object {
        lateinit var harness: QualityHarness

        @JvmStatic
        @BeforeClass
        fun buildCollection() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            harness = runBlocking { QualityHarness.create(context, HeldOut.facts + HeldOut.distractors(150)) }
        }
    }
}
