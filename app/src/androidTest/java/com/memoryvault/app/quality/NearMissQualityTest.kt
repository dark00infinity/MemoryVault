package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sqrt

/**
 * Near-miss questions over the locked collection: something related is saved, but not what is asked for, so the only
 * right answer is "I couldn't find that". Reports correct refusals per category with a Wilson 95% interval, and writes
 * outcomes_nearmiss.jsonl for research/stats.py.
 *
 * Only reviewed questions count (NearMissCase.draft = false). To see how the unreviewed drafts do: -e drafts include.
 *   adb shell am instrument -w -e class com.memoryvault.app.quality.NearMissQualityTest [-e drafts include] \
 *     com.memoryvault.app.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class NearMissQualityTest {

    private val report = StringBuilder()

    private fun say(line: String) {
        Log.i("QUALITY", line)
        report.appendLine(line)
        runCatching { File(harness.context.filesDir, "quality_nearmiss_live.txt").appendText(line + "\n") }
    }

    private fun questions(): List<NearMissCase> {
        val includeDrafts = InstrumentationRegistry.getArguments().getString("drafts") == "include"
        return if (includeDrafts) NearMiss.cases else NearMiss.scored
    }

    @Test
    fun refusalsOnNearMisses() = runBlocking {
        assumeTrue("model not downloaded on this device", harness.modelAvailable)
        val cases = questions()
        assumeTrue("no reviewed near-miss questions yet (pass -e drafts include to try the drafts)", cases.isNotEmpty())
        val outcomes = OutcomeLog.forSet("nearmiss", harness.context)
        val byCategory = LinkedHashMap<NearMissCategory, IntArray>()
        for (nm in cases) {
            val (retrieval, answer) = harness.answer(nm.question)
            val problems = QualityHarness.judge(nm.asCase(), answer, harness.llm.notFoundMessage)
            val counts = byCategory.getOrPut(nm.category) { IntArray(2) }
            counts[1]++
            if (problems.isEmpty()) counts[0]++
            outcomes.record(nm.asCase(), problems.isEmpty(), answer, retrieval.sources.map { it.filename }, problems + (if (nm.draft) listOf("draft") else emptyList()), evidence = retrieval.evidence)
            say("${if (problems.isEmpty()) "REFUSED" else "ANSWERED"} [${nm.category}] ${nm.question}  (related: ${nm.relatedItem})" +
                if (problems.isEmpty()) "" else "\n      -> ${answer.trim().replace('\n', ' ')}")
        }
        say("")
        var right = 0
        var all = 0
        byCategory.forEach { (category, counts) ->
            right += counts[0]
            all += counts[1]
            say("CATEGORY $category: ${counts[0]}/${counts[1]} correct refusals, ${wilson(counts[0], counts[1])}")
        }
        say("NEAR MISSES: $right/$all correct refusals, ${wilson(right, all)}")
        File(harness.context.filesDir, "quality_nearmiss.txt").writeText(report.toString())
    }

    private fun wilson(successes: Int, n: Int): String {
        if (n == 0) return "no questions"
        val z = 1.96
        val p = successes.toDouble() / n
        val denominator = 1 + z * z / n
        val centre = (p + z * z / (2 * n)) / denominator
        val half = z * sqrt(p * (1 - p) / n + z * z / (4.0 * n * n)) / denominator
        return "%.1f%% (95%% interval %.1f to %.1f)".format(100 * p, 100 * (centre - half), 100 * (centre + half))
    }

    companion object {
        lateinit var harness: QualityHarness

        @JvmStatic
        @BeforeClass
        fun buildCollection() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            harness = runBlocking { QualityHarness.create(context, Locked.facts + Locked.distractors(160)) }
        }
    }
}
