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
import java.util.Random

/**
 * Robustness measured directly, not through accuracy: the same question should get the same result
 * when it is typed with a typo, shouted, wrapped in chatter, or asked of a vault three times as full
 * (metamorphic testing). A "violation" is a question that was answered right as asked and is not
 * after the change; the rest of the questions are unaffected by it.
 *
 * -e set english|locked chooses the questions (default english; the locked set is for final measurements only).
 * Retrieval checks need no model. Answer checks need the model and run -e limit questions (default 40).
 */
@RunWith(AndroidJUnit4::class)
class InvarianceTest {

    private val report = StringBuilder()

    private fun say(line: String) {
        Log.i("INVARIANCE", line)
        report.appendLine(line)
        runCatching { File(base.context.filesDir, "invariance_live.txt").appendText(line + "\n") }
    }

    private class Variant(val name: String, val change: (String, Random) -> String)

    private val variants = listOf(
        Variant("typo") { q, r -> typo(q, r) },
        Variant("shouted") { q, _ -> "  " + q.trim().uppercase() + " ???  " },
        Variant("chatty") { q, _ -> "hey so I was wondering if you could tell me, " + q.trim().replaceFirstChar { it.lowercase() } + " because I keep forgetting" },
        Variant("two typos") { q, r -> typo(typo(q, r), r) },
        Variant("chatter at the end") { q, _ -> q.trim() + ", thanks, I always forget this and it is driving me mad" },
        Variant("trailing punctuation") { q, _ -> q.trim().trimEnd('?', '.', '!') + " ?!" },
    )

    /** Swaps two neighbouring letters inside one word of at least five letters. */
    private fun typo(question: String, random: Random): String {
        val words = Regex("[A-Za-z]{5,}").findAll(question).toList()
        if (words.isEmpty()) return question
        val word = words[random.nextInt(words.size)]
        val at = word.range.first + 1 + random.nextInt(word.value.length - 2)
        val chars = question.toCharArray()
        val t = chars[at]; chars[at] = chars[at + 1]; chars[at + 1] = t
        return String(chars)
    }

    private fun cases(): List<Case> = if (set == "locked") Locked.cases else Corpus.cases

    private fun rank(harness: QualityHarness, case: Case, question: String): Int = runBlocking {
        harness.pipeline.retrieve(question.trim()).chunks.map { it.fileId }.indexOfFirst { it in case.docs }
    }

    @Test
    fun retrievalHoldsUnderChangesToTheQuestion() = runBlocking<Unit> {
        val gold = cases().filter { it.docs.isNotEmpty() }
        val baseline = gold.associateWith { rank(base, it, it.question) }
        val answered = gold.filter { baseline.getValue(it) >= 0 }
        say("SET $set: ${gold.size} questions with a known item, ${answered.size} found in the top five as asked, ${gold.count { baseline.getValue(it) == 0 }} ranked first")
        for (variant in variants) {
            val random = Random(2718)
            var kept = 0
            var keptFirst = 0
            val first = answered.count { baseline.getValue(it) == 0 }
            val lost = ArrayList<String>()
            for (case in answered) {
                val changed = variant.change(case.question, random)
                val now = rank(base, case, changed)
                if (now >= 0) kept++ else lost.add("${case.question.trim()}  =>  ${changed.trim()}")
                if (baseline.getValue(case) == 0 && now == 0) keptFirst++
            }
            say("RETRIEVAL ${variant.name}: ${kept}/${answered.size} still in the top five, $keptFirst/$first still first")
            lost.forEach { say("  LOST  $it") }
        }
    }

    @Test
    fun retrievalHoldsWhenTheVaultIsThreeTimesFuller() = runBlocking<Unit> {
        val gold = cases().filter { it.docs.isNotEmpty() }
        var answered = 0
        var kept = 0
        var firstBefore = 0
        var firstAfter = 0
        val lost = ArrayList<String>()
        for (case in gold) {
            val before = rank(base, case, case.question)
            if (before < 0) continue
            answered++
            val after = rank(crowded, case, case.question)
            if (after >= 0) kept++ else lost.add(case.question.trim())
            if (before == 0) firstBefore++
            if (after == 0) firstAfter++
        }
        say("RETRIEVAL with ${crowdedExtra} more items: $kept/$answered still in the top five; ranked first $firstBefore before, $firstAfter after")
        lost.forEach { say("  LOST  $it") }
    }

    /**
     * Changes to the vault that should not change what is found for a question: the items saved in another order, one
     * unrelated item added, and a copy of every item added (identical text is included once, so a copy must not push the
     * original out). Retrieval only; needs no model. A question counts as lost when it was found as asked and is not now.
     */
    @Test
    fun retrievalHoldsWhenTheVaultChangesInWaysThatShouldNotMatter() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val facts = if (set == "locked") Locked.facts else Corpus.docs
        val filler = if (set == "locked") 160 else 60
        val docs = facts + Locked.distractors(filler)
        val gold = cases().filter { it.docs.isNotEmpty() }
        val baseline = gold.associateWith { rank(base, it, it.question) }
        val answered = gold.filter { baseline.getValue(it) >= 0 }
        val copies = docs.map { it.copy(name = "copy_of_" + it.name) }
        val relations = listOf(
            "vault saved in another order" to docs.shuffled(Random(5)),
            "one unrelated item added" to docs + Doc("zz_garden_hose.txt", Kind.TEXT, lines = listOf("The garden hose is stored behind the shed."), daysAgo = 40),
            "a copy of every item added" to docs + copies,
        )
        for ((name, vault) in relations) {
            val changed = QualityHarness.create(context, vault)
            var kept = 0
            val lost = ArrayList<String>()
            for (case in answered) {
                val wanted = case.docs + case.docs.map { "copy_of_$it" }
                val now = changed.pipeline.retrieve(case.question.trim()).chunks.map { it.fileId }.indexOfFirst { it in wanted }
                if (now >= 0) kept++ else lost.add(case.question.trim())
            }
            say("RETRIEVAL $name: $kept/${answered.size} still in the top five (${answered.size - kept} lost)")
            lost.forEach { say("  LOST  $it") }
        }
    }

    /** Answers: right as asked, still right after the change. Needs the model. */
    @Test
    fun answersHoldUnderChanges() = runBlocking<Unit> {
        assumeTrue("model not downloaded on this device", base.modelAvailable)
        val limit = InstrumentationRegistry.getArguments().getString("limit")?.toIntOrNull() ?: 40
        val pool = cases().filter { it.docs.isNotEmpty() && it.category != "date" && it.category != "reasoning" }.take(limit)
        val random = Random(99)
        val changes = listOf("typo" to variants[0], "shouted" to variants[1], "chatty" to variants[2])
        val kept = IntArray(changes.size + 1)
        var right = 0
        for (case in pool) {
            val (_, answer) = base.answer(case.question)
            if (QualityHarness.judge(case, answer, base.llm.notFoundMessage).isNotEmpty()) continue
            right++
            changes.forEachIndexed { i, (name, variant) ->
                val changed = variant.change(case.question, random)
                val (_, again) = base.answer(changed)
                val problems = QualityHarness.judge(case, again, base.llm.notFoundMessage)
                if (problems.isEmpty()) kept[i]++ else say("  ANSWER LOST ($name) ${case.question.trim()}  =>  ${changed.trim()}\n      -> ${again.trim().replace('\n', ' ')}")
            }
            val (_, crowdedAnswer) = crowded.answer(case.question)
            if (QualityHarness.judge(case, crowdedAnswer, base.llm.notFoundMessage).isEmpty()) kept[changes.size]++
            else say("  ANSWER LOST (fuller vault) ${case.question.trim()}\n      -> ${crowdedAnswer.trim().replace('\n', ' ')}")
        }
        say("ANSWERS right as asked: $right of ${pool.size}")
        changes.forEachIndexed { i, (name, _) -> say("ANSWERS $name: ${kept[i]}/$right still right") }
        say("ANSWERS fuller vault: ${kept[changes.size]}/$right still right")
    }

    /** Questions the vault cannot answer must still be refused when it is fuller. Needs the model. */
    @Test
    fun refusalsHoldWhenTheVaultIsFuller() = runBlocking<Unit> {
        assumeTrue("model not downloaded on this device", base.modelAvailable)
        val pool = cases().filter { it.notFound }
        var refusedBefore = 0
        var refusedAfter = 0
        for (case in pool) {
            val (_, a) = base.answer(case.question)
            val (_, b) = crowded.answer(case.question)
            val before = QualityHarness.judge(case, a, base.llm.notFoundMessage).isEmpty()
            val after = QualityHarness.judge(case, b, base.llm.notFoundMessage).isEmpty()
            if (before) refusedBefore++
            if (after) refusedAfter++
            if (before && !after) say("  REFUSAL LOST  ${case.question.trim()}\n      -> ${b.trim().replace('\n', ' ')}")
        }
        say("REFUSALS: $refusedBefore/${pool.size} refused as asked, $refusedAfter/${pool.size} with $crowdedExtra more items")
    }

    companion object {
        lateinit var base: QualityHarness
        lateinit var crowded: QualityHarness
        var set = "english"
        var crowdedExtra = 0

        @JvmStatic
        @BeforeClass
        fun build() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            set = InstrumentationRegistry.getArguments().getString("set") ?: "english"
            val facts = if (set == "locked") Locked.facts else Corpus.docs
            val filler = if (set == "locked") 160 else 60
            crowdedExtra = filler * 2
            base = runBlocking { QualityHarness.create(context, facts + Locked.distractors(filler)) }
            // The same items plus twice as many look-alikes again (the generator's first items repeat, so these are new ones).
            crowded = runBlocking { QualityHarness.create(context, facts + Locked.distractors(filler * 3)) }
        }
    }
}
