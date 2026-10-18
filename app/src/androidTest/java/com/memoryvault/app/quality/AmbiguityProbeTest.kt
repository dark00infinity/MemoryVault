package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.common.text.WordTokenizer
import com.memoryvault.app.ml.rag.AmbiguityDetector
import kotlinx.coroutines.runBlocking
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Measures, without changing the app, how often [AmbiguityDetector] would call a question
 * ambiguous on the question sets: it should rarely fire on questions with one right item, and it
 * should fire on questions that several items could answer. -e set english|locked.
 */
@RunWith(AndroidJUnit4::class)
class AmbiguityProbeTest {

    private fun say(line: String) = Log.i("AMBIGUITY", line)

    @Test
    fun probe() = runBlocking {
        val cases = if (set == "locked") Locked.cases else Corpus.cases
        var gold = 0
        var goldFlagged = 0
        var goldFlaggedWithGold = 0
        var other = 0
        var otherFlagged = 0
        for (case in cases) {
            val words = WordTokenizer.words(case.question).map { it.text }
            val result = harness.keywordSearch.search(words)
            val candidates = AmbiguityDetector.candidates(result.itemScores, result.keywords)
            val hasGold = case.docs.isNotEmpty()
            if (hasGold) gold++ else other++
            if (candidates != null) {
                if (hasGold) {
                    goldFlagged++
                    if (candidates.any { it in case.docs }) goldFlaggedWithGold++
                } else {
                    otherFlagged++
                }
                say("FLAG [${case.category}] ${case.question.trim()}  gold=${case.docs}  candidates=$candidates")
            }
        }
        say("SET $set: questions with one known item: $goldFlagged of $gold called ambiguous (gold item among the candidates in $goldFlaggedWithGold)")
        say("SET $set: other questions (not found, days, lists): $otherFlagged of $other called ambiguous")
    }

    companion object {
        lateinit var harness: QualityHarness
        var set = "english"

        @JvmStatic
        @BeforeClass
        fun build() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            set = InstrumentationRegistry.getArguments().getString("set") ?: "english"
            harness = runBlocking {
                if (set == "locked") QualityHarness.create(context, Locked.facts + Locked.distractors(160))
                else QualityHarness.create(context, Corpus.docs + Locked.distractors(60))
            }
        }
    }
}
