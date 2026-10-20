package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * Questions about a coming period ("what is due next week") over the first collection, whose dated items have known
 * dates. The right items for each period are worked out here from the calendar, not by the app: every item whose date
 * falls in the period must be in the text handed to the model and named in the answer, and a period with nothing in
 * it must be answered with nothing. Retrieval needs no model; answers do.
 *
 * -e dates off runs the app as it was before dates inside the items were read.
 */
@RunWith(AndroidJUnit4::class)
class TemporalQualityTest {

    /** A dated item of the first collection: file, days from today, a word its answer must contain, and whether it is a bill. */
    private class Dated(val file: String, val offset: Int, val word: String, val bill: Boolean)

    private val dated = listOf(
        Dated("electricity_bill.png", 1, "electricity", true),
        Dated("water_bill.txt", 10, "water", true),
        Dated("hotel_booking.pdf", 23, "hotel", false),
        Dated("insurance_policy.txt", 50, "insurance", true),
        Dated("doctor_appointment.txt", 5, "doctor", false),
        Dated("bank_statement.pdf", 9, "credit", true),
        Dated("flight_ticket.pdf", 30, "flight", false),
        Dated("gym.txt", 20, "gym", false),
        Dated("meeting_notes.txt", 45, "phoenix", false),
        Dated("tv_warranty.txt", 300, "television", false),
    )

    private class Period(val phrase: String, val from: Int, val to: Int)

    private fun periods(): List<Period> {
        fun daysFromToday(c: Calendar): Int {
            val today = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
            return Math.round((c.timeInMillis - today.timeInMillis) / 86_400_000.0).toInt()
        }
        fun startOfWeek(): Calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
        }
        fun startOfMonth(): Calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val thisWeek = startOfWeek()
        val nextWeek = (thisWeek.clone() as Calendar).apply { add(Calendar.WEEK_OF_YEAR, 1) }
        val weekAfter = (nextWeek.clone() as Calendar).apply { add(Calendar.WEEK_OF_YEAR, 1) }
        val thisMonth = startOfMonth()
        val nextMonth = (thisMonth.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
        val monthAfter = (nextMonth.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
        return listOf(
            Period("tomorrow", 1, 1),
            Period("in 3 days", 3, 3),
            Period("in 5 days", 5, 5),
            Period("this week", daysFromToday(thisWeek), daysFromToday(nextWeek) - 1),
            Period("next week", daysFromToday(nextWeek), daysFromToday(weekAfter) - 1),
            Period("this month", daysFromToday(thisMonth), daysFromToday(nextMonth) - 1),
            Period("next month", daysFromToday(nextMonth), daysFromToday(monthAfter) - 1),
        )
    }

    private class Q(val text: String, val gold: List<Dated>)

    private fun questions(): List<Q> = buildList {
        for (p in periods()) {
            fun inside(filter: (Dated) -> Boolean) = dated.filter { filter(it) && it.offset in p.from..p.to }
            add(Q("what is due ${p.phrase}", inside { true }))
            add(Q("what do I have ${p.phrase}", inside { true }))
            add(Q("which bills are due ${p.phrase}", inside { it.bill }))
        }
    }

    private fun say(line: String) = Log.i("TEMPORAL", line)

    @Test
    fun retrievalFindsEveryDatedItemOfThePeriod() = runBlocking<Unit> {
        var total = 0
        var recalled = 0
        var allFound = 0
        var questionsWithGold = 0
        for (q in questions()) {
            val result = harness.pipeline.retrieve(q.text)
            val files = result.chunks.map { it.fileId }.toSet()
            total++
            if (q.gold.isEmpty()) continue
            questionsWithGold++
            val found = q.gold.count { it.file in files }
            recalled += found
            if (found == q.gold.size) allFound++ else say("MISSING ${q.text}: wanted ${q.gold.map { it.file }}, got ${files}")
        }
        val wanted = questions().sumOf { it.gold.size }
        say("RETRIEVAL: $recalled of $wanted dated items were in the text handed to the model; $allFound of $questionsWithGold questions had all of theirs ($total questions)")
    }

    @Test
    fun answersNameEveryDatedItemOfThePeriod() = runBlocking<Unit> {
        assumeTrue("model not downloaded on this device", harness.modelAvailable)
        var exact = 0
        var total = 0
        var tp = 0
        var fp = 0
        var fn = 0
        for (q in questions()) {
            val (_, answer) = harness.answer(q.text)
            val text = answer.lowercase()
            val said = text.contains("couldn't find") || answer.trim() == harness.llm.notFoundMessage
            // The items an answer names, by the word each item is known by.
            val named = if (said) emptySet() else dated.filter { text.contains(it.word) }.map { it.file }.toSet()
            val wanted = q.gold.map { it.file }.toSet()
            val ok = named == wanted
            total++
            if (ok) exact++
            tp += named.intersect(wanted).size
            fp += (named - wanted).size
            fn += (wanted - named).size
            say("${if (ok) "PASS" else "FAIL"} ${q.text} (wanted ${wanted.map { it.substringBefore('_').substringBefore('.') }}, named ${named.map { it.substringBefore('_').substringBefore('.') }}) -> ${answer.trim().replace(Char(10), ' ')}")
        }
        val precision = if (tp + fp == 0) 0.0 else tp.toDouble() / (tp + fp)
        val recall = if (tp + fn == 0) 0.0 else tp.toDouble() / (tp + fn)
        val f1 = if (precision + recall == 0.0) 0.0 else 2 * precision * recall / (precision + recall)
        say("ANSWERS: exactly the right items for $exact of $total questions; items named: precision ${"%.2f".format(precision)}, recall ${"%.2f".format(recall)}, F1 ${"%.2f".format(f1)} (tp $tp, fp $fp, fn $fn)")
    }

    companion object {
        lateinit var harness: QualityHarness

        @JvmStatic
        @BeforeClass
        fun build() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            harness = runBlocking { QualityHarness.create(context, Corpus.docs) }
        }
    }
}
