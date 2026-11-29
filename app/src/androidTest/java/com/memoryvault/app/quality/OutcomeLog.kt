package com.memoryvault.app.quality

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * One line per answered question, written to outcomes_<set>.jsonl in the app's files folder, so that two runs can be
 * compared question by question (research/stats.py: Wilson intervals per group, exact McNemar test on the pairs).
 *
 * A line holds: id (stable for the set and the question), set, group (the question's category), correct, question,
 * answer, sources (file names shown under the answer) and flags (what the judge found wrong).
 *
 * Pull it with: adb exec-out run-as com.memoryvault.app cat files/outcomes_locked.jsonl > outcomes_locked.jsonl
 */
class OutcomeLog(private val file: File, private val set: String) {

    private val results = LinkedHashMap<String, Pair<Boolean, String>>()

    init {
        file.delete()
    }

    /** [evidence] is the saved text the answer was given (for the offline answer checker, research/offline_checker.py). [tags] are extra labels of the question (position, document type, script ...) that research/longdoc_report.py groups by. */
    fun record(case: Case, correct: Boolean, answer: String, sources: List<String>, flags: List<String> = emptyList(), tags: Map<String, String> = emptyMap(), evidence: String = "") {
        val id = id(set, case.question)
        results[id] = correct to case.question.trim()
        file.appendText(
            JSONObject()
                .put("id", id)
                .put("set", set)
                .put("group", case.category)
                .put("correct", correct)
                .put("question", case.question.trim())
                .put("answer", answer.trim())
                .put("sources", JSONArray(sources))
                .put("flags", JSONArray(flags))
                .put("tags", JSONObject(tags))
                .put("evidence", evidence)
                .put("stages", JSONObject(stageSource?.invoke().orEmpty()))
                .toString() + "\n",
        )
    }

    /** The must-pass questions that were answered wrongly in this run (see [MustPassCore]); empty when none regressed. */
    fun mustPassRegressions(): List<String> {
        val core = MustPassCore.ids()
        return results.filter { (id, result) -> id in core && !result.first }.map { it.value.second }
    }

    /** How many of the must-pass questions this run answered, and how many were part of it. */
    fun mustPassSummary(): String {
        val core = MustPassCore.ids()
        if (core.isEmpty()) return "MUST-PASS CORE: not frozen yet (see research/stats.py freeze-core)"
        val asked = results.filterKeys { it in core }
        val failed = mustPassRegressions()
        return if (failed.isEmpty()) "MUST-PASS CORE: all ${asked.size} asked here passed"
        else "MUST-PASS REGRESSION: ${failed.size} of ${asked.size} failed: " + failed.joinToString(" | ")
    }

    companion object {
        /**
         * The stages of the answer just given, set by [QualityHarness]: "model" is what the generator wrote, before any of the
         * app's text handling; "answer" what the no-answer check released; "verifier" its decision. The shown text is "answer"
         * in the record. Lets a run say whether a wrong answer came from the model or from the app's own text path.
         */
        @Volatile
        var stageSource: (() -> Map<String, String>)? = null

        /** A short stable id: the same set and question give the same id in every run. */
        fun id(set: String, question: String): String =
            MessageDigest.getInstance("SHA-1").digest("$set|${question.trim()}".toByteArray())
                .joinToString("") { "%02x".format(it) }.take(12)

        fun forSet(set: String, context: android.content.Context = InstrumentationRegistry.getInstrumentation().targetContext) =
            OutcomeLog(File(context.filesDir, "outcomes_$set.jsonl"), set)
    }
}

/**
 * About 50 questions from the existing sets that pass today, spread over the groups. A change that breaks one of them is
 * a regression even when the totals go up. The list is frozen from a baseline run:
 *
 *   python research/stats.py freeze-core outcomes_english.jsonl outcomes_heldout.jsonl outcomes_locked.jsonl \
 *       > app/src/androidTest/assets/must_pass_core.txt
 *
 * One id per line; lines starting with # are comments. Until it is frozen the list is empty and nothing is checked.
 */
object MustPassCore {
    fun ids(): Set<String> = runCatching {
        InstrumentationRegistry.getInstrumentation().context.assets.open("must_pass_core.txt").bufferedReader().useLines { lines ->
            lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { it.substringBefore(' ') }.toSet()
        }
    }.getOrDefault(emptySet())
}
