package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.date.IcuRelativeDates
import com.memoryvault.app.ml.facts.Candidate
import com.memoryvault.app.ml.facts.CandidateExtractor
import com.memoryvault.app.ml.facts.FactExtractor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/**
 * The fact ledger on the items behind the three older question sets (Corpus, HeldOut, Locked), task P11 gate.
 *
 *   writeTemplate   no model needed: lists every candidate value of every item in gold_roles_template.csv (in the app's
 *                   files folder) for the project owner to label
 *   rolesAgainstGold  needs the answer model and app/src/androidTest/assets/gold_roles.csv: reports document-type accuracy, role
 *                   accuracy, false facts, candidate recall and seconds per item
 *
 * The gold file has the template's columns: set,item,doc_type,cand_id,kind,candidate_text,role,note. The labeller fills
 * doc_type (on any row of the item; one of the document types in FactVocabulary) and role (one of FactVocabulary.ROLES, or
 * empty / other when the value plays no role worth keeping) on each candidate row, and may add rows with kind EXTRA and the
 * text of a value the extractor missed (these measure candidate recall).
 */
@RunWith(AndroidJUnit4::class)
class FactQualityTest {

    private val locales = listOf(Locale.ENGLISH)
    private val candidates = CandidateExtractor(DateResolver(IcuRelativeDates(locales), locales))
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val now = System.currentTimeMillis()

    /** Every item of the three sets with its text as the app reads it. */
    private val items: List<Triple<String, String, String>> by lazy {
        fun textOf(doc: Doc) = (if (doc.pdfPages.isNotEmpty()) doc.pdfPages.flatten() else doc.lines).let { lines ->
            if (doc.note.isBlank()) lines.joinToString("\n") else lines.joinToString("\n") + "\n\nUser Note: " + doc.note
        }
        (Corpus.docs.map { Triple("english", it.name, textOf(it)) } +
            HeldOut.facts.map { Triple("heldout", it.name, textOf(it)) } +
            Locked.facts.map { Triple("locked", it.name, textOf(it)) })
    }

    private fun csv(vararg cells: String) = cells.joinToString(",") { "\"" + it.replace("\"", "\"\"") + "\"" }

    @Test
    fun writeTemplate() {
        val out = StringBuilder(csv("set", "item", "doc_type", "cand_id", "kind", "candidate_text", "role", "note")).append('\n')
        var total = 0
        for ((set, item, text) in items) {
            val found = candidates.extract(text, now)
            total += found.size
            if (found.isEmpty()) out.append(csv(set, item, "", "0", "NONE", "", "", "no candidate values")).append('\n')
            found.forEach { out.append(csv(set, item, "", it.id.toString(), it.kind.name, it.text, "", "")).append('\n') }
        }
        File(context.filesDir, "gold_roles_template.csv").writeText(out.toString())
        Log.i("QUALITY", "gold template: ${items.size} items, $total candidates")
    }

    private class GoldRow(val set: String, val item: String, val docType: String, val kind: String, val text: String, val role: String)

    private fun readGold(): List<GoldRow>? {
        val stream = runCatching { InstrumentationRegistry.getInstrumentation().context.assets.open("gold_roles.csv") }.getOrNull() ?: return null
        val rows = ArrayList<GoldRow>()
        stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.drop(1).filter { it.isNotBlank() }.forEach { line ->
                val c = parseCsvLine(line)
                if (c.size >= 7) rows.add(GoldRow(c[0], c[1], c[2].trim(), c[4].trim(), c[5], c[6].trim().lowercase()))
            }
        }
        return rows
    }

    private fun parseCsvLine(line: String): List<String> {
        val cells = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                quoted && ch == '"' && line.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                ch == ',' && !quoted -> { cells.add(cell.toString()); cell.clear() }
                else -> cell.append(ch)
            }
            i++
        }
        cells.add(cell.toString())
        return cells
    }

    @Test
    fun rolesAgainstGold() = runBlocking {
        val gold = readGold()
        assumeTrue("no gold_roles.csv in app/src/androidTest/assets yet (label gold_roles_template.csv first)", gold != null)
        gold!!
        val harness = QualityHarness.create(context, emptyList())
        assumeTrue("model not downloaded on this device", harness.modelAvailable)
        harness.llm.ensureModelLoaded()
        val extractor = FactExtractor(candidates) { prompt, constraint -> harness.llm.complete(prompt, 400, greedy = true, constraint = constraint) }

        val labelled = gold.groupBy { it.set to it.item }
        var docTypeRight = 0
        var docTypeAsked = 0
        var roleRight = 0
        var roleWrong = 0
        var roleMissed = 0
        var falseFacts = 0
        var extraFound = 0
        var extraTotal = 0
        var seconds = 0.0
        var itemsRun = 0
        val predictions = StringBuilder(csv("set", "item", "doc_type", "cand_id", "kind", "candidate_text", "role", "note")).append('\n')
        for ((set, item, text) in items) {
            val rows = labelled[set to item] ?: continue
            val started = System.nanoTime()
            val result = extractor.extract(text, now) ?: continue
            seconds += (System.nanoTime() - started) / 1e9
            itemsRun++
            val goldType = rows.map { it.docType }.firstOrNull { it.isNotEmpty() }
            if (goldType != null) {
                docTypeAsked++
                if (goldType == result.docType) docTypeRight++
            }
            val predicted = result.facts.associate { (it.candidate.start to it.candidate.end) to it.role }
            for (c in result.candidates) {
                val goldRow = rows.firstOrNull { it.kind == c.kind.name && it.text == c.text }
                val goldRole = goldRow?.role?.takeIf { it.isNotEmpty() && it != "other" }
                val role = predicted[c.start to c.end]
                when {
                    goldRole != null && role == goldRole -> roleRight++
                    goldRole != null && role != null -> roleWrong++
                    goldRole != null -> roleMissed++
                    role != null && goldRow != null -> falseFacts++
                }
                predictions.append(csv(set, item, result.docType, c.id.toString(), c.kind.name, c.text, role.orEmpty(), if (goldRole != null && role != goldRole) "gold: $goldRole" else "")).append('\n')
            }
            rows.filter { it.kind == "EXTRA" }.forEach { extra ->
                extraTotal++
                if (result.candidates.any { it.text == extra.text }) extraFound++
            }
        }
        val goldFacts = roleRight + roleWrong + roleMissed
        fun pct(a: Int, b: Int) = if (b == 0) "n/a" else "%.1f%%".format(100.0 * a / b)
        val lines = listOf(
            "ITEMS: $itemsRun labelled items read, %.2f s per item".format(if (itemsRun == 0) 0.0 else seconds / itemsRun),
            "DOC TYPE: $docTypeRight/$docTypeAsked (${pct(docTypeRight, docTypeAsked)})",
            "ROLES: right $roleRight, wrong role $roleWrong, missed $roleMissed of $goldFacts gold facts (accuracy ${pct(roleRight, goldFacts)})",
            "FALSE FACTS: $falseFacts candidates the labeller said play no role were given one",
            "CANDIDATE RECALL: $extraFound/$extraTotal values the extractor missed were found (none missed: ${if (extraTotal == 0) "no EXTRA rows" else pct(extraFound, extraTotal)})",
        )
        lines.forEach { Log.i("QUALITY", it) }
        File(context.filesDir, "quality_facts.txt").writeText(lines.joinToString("\n"))
        File(context.filesDir, "gold_roles_predicted.csv").writeText(predictions.toString())
        assertTrue("no labelled item was read", itemsRun > 0)
    }
}
