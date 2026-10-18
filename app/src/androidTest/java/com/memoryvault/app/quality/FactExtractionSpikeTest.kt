package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Spike: can the on-device model write "label: value" fact cards from a saved item's text that are
 * safe to search and show? The guard keeps a card only when its value occurs word for word in the
 * text it came from. Measured: how many cards are produced and survive the guard, how many of the
 * question sets' expected values are recovered by a kept card (recall), and time per chunk.
 * Cards are logged so their labels can be judged by eye. Go/no-go from the research report: recall
 * of at least 85%, kept cards correct at least 98% (judged from the log), under about 2 s a chunk.
 * -e set english|locked  -e prompt plain|example
 */
@RunWith(AndroidJUnit4::class)
class FactExtractionSpikeTest {

    private fun say(line: String) = Log.i("FACTS", line)

    private fun prompt(title: String, text: String, withExample: Boolean): String = buildString {
        append("Read the text and list the facts in it that a person might later look up: names, numbers, amounts, dates, places, references, deadlines.\n")
        append("Write one fact per line as: label: value\n")
        append("Rules: the label is a short noun phrase in the language of the text. The value is copied exactly from the text, character for character. ")
        append("Do not add anything that is not in the text. Do not repeat a fact.\n")
        if (withExample) {
            append("Example text: Dentist appointment with Dr Rao on 4 March at 5 PM, clinic room 3.\n")
            append("Example facts:\ndoctor: Dr Rao\nappointment date: 4 March\nappointment time: 5 PM\nroom: 3\n")
        }
        append("Item name: $title\nText: $text\nFacts:")
    }

    private data class Card(val label: String, val value: String)

    /** "label: value" lines; bullets and numbering are ignored. */
    private fun parse(reply: String): List<Card> = reply.lines().mapNotNull { raw ->
        val line = raw.trim().trimStart('-', '*', '•', ' ').replace(Regex("^\\d+[.)]\\s*"), "")
        val colon = line.indexOf(':')
        if (colon <= 0 || colon == line.length - 1) return@mapNotNull null
        val label = line.substring(0, colon).trim()
        val value = line.substring(colon + 1).trim().trim('"', '\'')
        if (label.isEmpty() || value.isEmpty()) null else Card(label, value)
    }

    @Test
    fun spike() = runBlocking<Unit> {
        assumeTrue("model not downloaded on this device", harness.modelAvailable)
        harness.llm.ensureModelLoaded()
        val withExample = InstrumentationRegistry.getArguments().getString("prompt") == "example"
        val chunkDao = harness.db.chunkDao()
        val kept = HashMap<String, MutableList<Card>>() // by item
        var produced = 0
        var passed = 0
        var chunks = 0
        var millis = 0L
        val docs = if (set == "locked") Locked.facts else Corpus.docs
        for (doc in docs) {
            for (chunk in chunkDao.getChunksForFile(doc.name)) {
                chunks++
                val started = System.currentTimeMillis()
                val reply = harness.llm.complete(prompt(doc.name.substringBeforeLast('.'), chunk.text, withExample), 160).orEmpty()
                millis += System.currentTimeMillis() - started
                val text = chunk.text.lowercase()
                for (card in parse(reply)) {
                    produced++
                    val ok = text.contains(card.value.lowercase())
                    if (ok) {
                        passed++
                        kept.getOrPut(doc.name) { ArrayList() }.add(card)
                    }
                    say("${if (ok) "KEEP" else "DROP"} ${doc.name} | ${card.label} | ${card.value}")
                }
            }
        }
        say("CARDS: $produced produced, $passed kept by the guard (${if (produced == 0) 0 else 100 * passed / produced}%), $chunks chunks, ${millis / maxOf(chunks, 1)} ms per chunk")

        // Recall: does a kept card of the right item hold one of the values the answer must contain?
        val cases = (if (set == "locked") Locked.cases else Corpus.cases).filter { it.docs.isNotEmpty() && it.any.isNotEmpty() && it.category != "date" && it.category != "reasoning" }
        var recovered = 0
        for (case in cases) {
            val cards = case.docs.flatMap { kept[it].orEmpty() }
            val hit = cards.any { card -> case.any.any { expected -> card.value.lowercase().contains(expected.lowercase()) || "${card.label} ${card.value}".lowercase().contains(expected.lowercase()) } }
            if (hit) recovered++ else say("NOT RECOVERED [${case.category}] ${case.question.trim()}  expected ${case.any}")
        }
        say("RECALL: $recovered of ${cases.size} expected values recovered by a kept card (${if (cases.isEmpty()) 0 else 100 * recovered / cases.size}%)")
    }

    companion object {
        lateinit var harness: QualityHarness
        var set = "english"

        @JvmStatic
        @BeforeClass
        fun build() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            set = InstrumentationRegistry.getArguments().getString("set") ?: "english"
            harness = runBlocking { QualityHarness.create(context, if (set == "locked") Locked.facts else Corpus.docs) }
        }
    }
}
