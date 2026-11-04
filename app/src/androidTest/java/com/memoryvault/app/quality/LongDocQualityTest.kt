package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.ml.ocr.OcrService
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sqrt

/**
 * The long-document set: 15 full-length invented items (statements, bills, a policy schedule, a rental agreement, a
 * discharge summary, pictures and notices) and 66 questions whose answers sit deep inside them. The other quality sets
 * have chunks of at most about 150 characters, so they cannot see whether an answer past the point where the search model
 * stops reading is found. Each question is tagged (see [LongDocTags]) with where its answer sits (START, MIDDLE, END), whether
 * it is past that cut-off for the old chunker (FITS or PAST_CUT), the item's type and script, and whether it is a near miss.
 *
 *   corpusIsValid       no model needed: checks the anchors and prints every question's tags
 *   retrievalByTag      dense-only and fused recall@5, per tag (-e retrieval dense | fused | both)
 *   answersAreCorrect   the whole path to the answer (needs the answer model on the phone)
 *
 * The three result files (outcomes_longdoc_dense / _fused / longdoc .jsonl) are read by research/longdoc_report.py.
 * The collection is built in a throw-away in-memory database (see the note in PROGRESS.md): this test never opens the
 * vault. Hindi and mixed items are a smoke check only.
 */
@RunWith(AndroidJUnit4::class)
class LongDocQualityTest {

    private val report = StringBuilder()
    private val args get() = InstrumentationRegistry.getArguments()

    private fun say(line: String) {
        Log.i("QUALITY", line)
        report.appendLine(line)
        runCatching { File(context.filesDir, "quality_longdoc_live.txt").appendText(line + "\n") }
    }

    private fun saveReport(name: String) {
        runCatching { File(context.filesDir, name).writeText(report.toString()) }
    }

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private class Tagged(val q: LongQuestion, val located: LongDocTags.Located) {
        fun tags(extra: Map<String, String> = emptyMap()): Map<String, String> = mapOf(
            "position" to located.position.name,
            "cut" to (located.cut?.name ?: "UNKNOWN"),
            "docType" to q.doc.type.name,
            "script" to q.doc.script.name,
            "kind" to q.kind.name,
            "doc" to q.doc.doc.name,
            "offset" to located.offset.toString(),
            "tokens" to (located.tokens?.toString() ?: ""),
            "smoke" to q.doc.smoke.toString(),
        ) + extra
    }

    private val tagged: List<Tagged> by lazy { LongDocs.questions.map { Tagged(it, LongDocTags.locate(it)) } }

    /** Problems that make the set unfit for use; empty when it is sound. */
    private fun validate(): List<String> {
        val problems = ArrayList<String>()
        for (t in tagged) {
            val q = t.q
            val count = LongDocs.docs.sumOf { LongDocTags.pattern(q.anchor).findAll(it.text).count() }
            if (q.kind == QKind.ANSWERABLE && count != 1) problems.add("anchor occurs $count times (must be once): ${q.anchor}")
            if (q.kind == QKind.NEAR_MISS && count < 1) problems.add("related field not found: ${q.anchor}")
            if (!t.located.inChunk && !q.doc.ocr) problems.add("anchor is not whole inside any chunk of the old chunker: ${q.anchor}")
        }
        val answerable = tagged.filter { it.q.kind == QKind.ANSWERABLE }
        val end = tagged.count { it.located.position == Position.END }
        if (end * 3 < tagged.size) problems.add("only $end of ${tagged.size} questions are END-position (need a third)")
        val pastCut = answerable.count { it.located.cut == Cut.PAST_CUT }
        if (pastCut < 15) problems.add("only $pastCut answerable questions are PAST_CUT (need at least 15)")
        val nearMiss = tagged.count { it.q.kind == QKind.NEAR_MISS }
        if (nearMiss !in 8..12) problems.add("$nearMiss near-miss questions (want 8 to 12)")
        return problems
    }

    private fun describeCorpus() {
        say("ITEMS")
        for (d in LongDocs.docs) say("ITEM ${d.doc.name} ${d.type} ${d.script} ${d.text.length} characters, ${d.doc.pdfPages.size} pages, kind ${d.doc.kind}")
        say("")
        tagged.forEachIndexed { i, t ->
            say("Q%02d %-9s %-6s %-8s %-9s %-7s off=%5d tok=%4s  %s".format(
                i + 1, t.q.kind, t.located.position, t.located.cut ?: "-", t.q.doc.type, t.q.doc.script, t.located.offset, t.located.tokens ?: "-", t.q.question,
            ))
        }
        say("")
        val answerable = tagged.filter { it.q.kind == QKind.ANSWERABLE }
        say("QUESTIONS: ${tagged.size} (${answerable.size} answerable, ${tagged.size - answerable.size} near-miss)")
        say("POSITION: " + Position.values().joinToString { p -> "$p ${tagged.count { it.located.position == p }}" } +
            "   (answerable only: " + Position.values().joinToString { p -> "$p ${answerable.count { it.located.position == p }}" } + ")")
        say("CUT (answerable): " + Cut.values().joinToString { c -> "$c ${answerable.count { it.located.cut == c }}" } +
            ", not found whole in a chunk ${answerable.count { it.located.cut == null }}")
        say("SCRIPT (answerable): " + Script.values().joinToString { s -> "$s ${answerable.count { it.q.doc.script == s }}" })
        say("TYPE (answerable): " + DocType.values().joinToString { t -> "$t ${answerable.count { it.q.doc.type == t }}" })
    }

    @Test
    fun corpusIsValid() {
        describeCorpus()
        val problems = validate()
        problems.forEach { say("PROBLEM $it") }
        saveReport("quality_longdoc_corpus.txt")
        assertTrue("the long-document set is not sound:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    /** For building the set: the lines of each item that are past the cut-off, as ranges, with the first line of each range. */
    @Test
    fun pastCutMap() {
        for (d in LongDocs.docs) {
            val lines = d.text.split('\n')
            val past = LongDocTags.pastCutLines(d)
            val ranges = ArrayList<IntRange>()
            for (i in past) if (ranges.isNotEmpty() && ranges.last().last == i - 1) ranges[ranges.size - 1] = ranges.last().first..i else ranges.add(i..i)
            say("MAP ${d.doc.name}: ${lines.size} lines, ${past.size} past the cut-off")
            ranges.forEach { say("   lines ${it.first}-${it.last}: ${lines[it.first].take(70)}") }
        }
        saveReport("quality_longdoc_map.txt")
    }

    /**
     * Shows what the model is given for questions and what it says, for finding why a retrieved answer is not used:
     * -e explain "part of a question|part of another". Needs the answer model.
     */
    @Test
    fun explainOne() = runBlocking {
        val wanted = args.getString("explain")?.split('|')?.map { it.trim() }?.filter { it.isNotEmpty() }
        assumeTrue("pass -e explain \"words of a question\"", !wanted.isNullOrEmpty())
        assumeTrue("model not downloaded on this device", harness.modelAvailable)
        harness.llm.ensureModelLoaded()
        for (part in wanted!!) {
            val t = tagged.firstOrNull { it.q.question.contains(part, ignoreCase = true) } ?: run { say("NO QUESTION CONTAINS: $part"); null } ?: continue
            val q = t.q
            val retrieval = harness.pipeline.retrieve(q.question)
            val pattern = LongDocTags.pattern(q.anchor)
            say("QUESTION: ${q.question}   (${t.located.position}, ${t.located.cut})")
            say("EXPECTED: ${q.any}   ANCHOR: ${q.anchor}")
            retrieval.chunks.forEachIndexed { i, c ->
                say("CHUNK ${i + 1}: ${c.fileId} ${c.text.length} characters, holds the answer: ${pattern.containsMatchIn(c.text)}, starts: ${c.text.take(70).replace('\n', '/')}")
            }
            say("PROMPT (${retrieval.augmentedPrompt.length} characters):")
            say(retrieval.augmentedPrompt)
            say("RAW REPLY: " + harness.llm.complete(retrieval.augmentedPrompt, 200).orEmpty())
            say("")
        }
        saveReport("quality_longdoc_explain.txt")
    }

    private fun chunkSummary() {
        runBlocking {
            val census = harness.db.chunkDao().modelCensus()
            say("CHUNKS BY EMBEDDING MODEL: " + census.joinToString { "${it.model.ifEmpty { "(none)" }}=${it.chunks}" })
            val fallback = census.filter { it.model == com.memoryvault.app.ml.rag.EmbeddingService.FALLBACK_MODEL_ID }.sumOf { it.chunks }
            say("FALLBACK-TAGGED CHUNKS: $fallback of ${census.sumOf { it.chunks }}")
            val lengths = ArrayList<Int>()
            for (d in LongDocs.docs) {
                val chunks = harness.db.chunkDao().getChunksForFile(d.doc.name)
                lengths += chunks.map { it.text.length }
                say("STORED ${d.doc.name}: ${chunks.size} chunks, longest ${chunks.maxOfOrNull { it.text.length } ?: 0}, median ${chunks.map { it.text.length }.sorted().let { if (it.isEmpty()) 0 else it[it.size / 2] }}")
            }
            say("STORED TOTAL: ${lengths.size} chunks, longest ${lengths.maxOrNull() ?: 0}")
            say("SETTINGS: truncateLongText=${harness.engine.truncateLongText}, chunker=${if (args.getString("chunker") == "tokens") "V2 (token budget)" else "V1 (characters)"}, embedder=${args.getString("embedder") ?: "bundled"}")
        }
    }

    @Test
    fun retrievalByTag() = runBlocking {
        val mode = args.getString("retrieval") ?: "both"
        val dense = OutcomeLog.forSet("longdoc_dense", context)
        val fused = OutcomeLog.forSet("longdoc_fused", context)
        chunkSummary()
        val denseHits = ArrayList<Pair<Tagged, Boolean>>()
        val fusedHits = ArrayList<Pair<Tagged, Boolean>>()
        var unverifiable = 0
        for (t in tagged.filter { it.q.kind == QKind.ANSWERABLE }) {
            val q = t.q
            val stored = harness.db.chunkDao().getChunksForFile(q.doc.doc.name).map { it.text }
            val pattern = LongDocTags.pattern(q.anchor)
            // The answer must be whole in a stored chunk of its item, or the question says nothing about retrieval
            // (a digit misread by OCR, or an anchor cut by a different chunker).
            if (stored.none { pattern.containsMatchIn(it) }) {
                unverifiable++
                say("UNVERIFIABLE [${q.doc.doc.name}] ${q.question}")
                continue
            }
            val case = q.toCase(t.located.cut)
            if (mode != "fused") {
                val results = harness.store.search(q.question, topK = 5)
                val answerHit = results.any { pattern.containsMatchIn(it.text) }
                val fileHit = results.any { it.fileId == q.doc.doc.name }
                dense.record(case, answerHit, "", results.map { it.fileId }, tags = t.tags(mapOf("fileHit" to fileHit.toString())))
                denseHits.add(t to answerHit)
                say("${if (answerHit) "DENSE-HIT " else if (fileHit) "DENSE-FILE" else "DENSE-MISS"} ${t.located.cut} ${t.located.position} ${q.question}")
            }
            if (mode != "dense") {
                val result = harness.pipeline.retrieve(q.question)
                val answerHit = result.chunks.any { pattern.containsMatchIn(it.text) }
                val fileHit = result.chunks.any { it.fileId == q.doc.doc.name }
                fused.record(case, answerHit, "", result.chunks.map { it.fileId }, tags = t.tags(mapOf("fileHit" to fileHit.toString())))
                fusedHits.add(t to answerHit)
                say("${if (answerHit) "FUSED-HIT " else if (fileHit) "FUSED-FILE" else "FUSED-MISS"} ${t.located.cut} ${t.located.position} ${q.question}")
            }
        }
        say("")
        say("UNVERIFIABLE QUESTIONS (answer not whole in a stored chunk): $unverifiable")
        if (denseHits.isNotEmpty()) summarise("DENSE-ONLY recall@5 (answer text inside the top five chunks)", denseHits)
        if (fusedHits.isNotEmpty()) summarise("FUSED recall@5 (the chunks the app sends to the model)", fusedHits)
        saveReport("quality_longdoc_retrieval.txt")
        assertTrue("no question was measured", denseHits.isNotEmpty() || fusedHits.isNotEmpty())
    }

    /**
     * Step R2.9b: for every verifiable answerable question (the PAST_CUT ones first in the report), where the chunk that holds
     * the answer ranks in each search channel, in the fused order and in the prompt, and what stood in front of it. Changes
     * nothing in the app; the pipeline only reports (RetrievalPipeline.fusionTrace). -e cut PAST_CUT limits it to one cut.
     * Written to quality_longdoc_fusion.txt (readable) and quality_longdoc_fusion.jsonl (one object per question).
     */
    @Test
    fun fusionDiagnostic() = runBlocking {
        val only = args.getString("cut")
        var trace: com.memoryvault.app.ml.rag.FusionTrace? = null
        harness.pipeline.fusionTrace = { trace = it }
        val json = StringBuilder()
        val order = listOf("dense", "correctedDense", "keyword", "expansionKeyword", "expansionDense", "dateSaved", "dateContent")
        val names = HashMap<String, String>()
        suspend fun name(id: String): String = names.getOrPut(id) {
            val c = harness.db.chunkDao().getChunksByIds(listOf(id)).firstOrNull()
            if (c == null) id else "${c.fileId.substringBeforeLast('.')}#${c.chunkIndex}"
        }
        val rows = tagged.filter { it.q.kind == QKind.ANSWERABLE && (only == null || it.located.cut?.name == only) }
            .sortedBy { if (it.located.cut == Cut.PAST_CUT) 0 else 1 }
        for (t in rows) {
            val q = t.q
            val pattern = LongDocTags.pattern(q.anchor)
            val right = harness.db.chunkDao().getChunksForFile(q.doc.doc.name).filter { pattern.containsMatchIn(it.text) }
            if (right.isEmpty()) continue
            harness.pipeline.retrieve(q.question)
            val tr = trace ?: continue
            // The right chunk that did best in the fused order (an overlap can put the answer in two chunks).
            val rightIds = right.map { it.id }
            val best = rightIds.minByOrNull { tr.fused.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }!!
            fun rank(list: List<String>) = list.indexOf(best).let { if (it < 0) null else it + 1 }
            val fusedRank = rank(tr.fused)
            val inPrompt = best in tr.selected
            val reason = tr.skipped[best] ?: if (fusedRank == null) "in no channel's list" else if (inPrompt) "" else "not reached"
            // What is in the prompt instead: each chosen chunk with the channels that ranked it in their top ten.
            val promptLines = tr.selected.map { id ->
                val where = order.mapNotNull { ch -> tr.channels[ch]?.indexOf(id)?.takeIf { it in 0..9 }?.let { "$ch ${it + 1}" } }
                "${name(id)} (fused ${tr.fused.indexOf(id) + 1}; ${if (where.isEmpty()) "no channel's top ten" else where.joinToString(", ")})"
            }
            val rightName = name(best)
            val ahead = tr.fused.take(fusedRank?.minus(1) ?: 5).map { id -> name(id) }
            // The class of what pushed it out: the same item, another item of the same type, another type.
            val lookAlike = tr.selected.filter { id ->
                val file = name(id).substringBefore('#')
                id !in rightIds && file != q.doc.doc.name.substringBeforeLast('.') &&
                    LongDocs.docs.firstOrNull { d -> d.doc.name.substringBeforeLast('.') == file }?.type == q.doc.type
            }
            val lookAlikeNames = lookAlike.map { name(it) }
            say("")
            say("${t.located.cut} ${t.located.position} [${q.doc.type}] ${q.question}")
            say("  right chunk $rightName; ranks " + order.joinToString(", ") { ch -> "$ch=${tr.channels[ch]?.let { rank(it) }?.toString() ?: "-"}" } +
                "; fused=${fusedRank ?: "-"}; ${if (inPrompt) "IN PROMPT" else "OUT of prompt: $reason"}")
            say("  prompt holds: " + promptLines.joinToString(" | "))
            if (!inPrompt) say("  look-alike items in the prompt: ${lookAlike.size} (${lookAlikeNames.joinToString()})")
            json.appendLine(
                org.json.JSONObject()
                    .put("question", q.question).put("cut", t.located.cut?.name).put("position", t.located.position.name).put("docType", q.doc.type.name)
                    .put("rightChunk", rightName)
                    .put("ranks", org.json.JSONObject(order.associateWith { ch -> tr.channels[ch]?.let { rank(it) } ?: JSONObjectNull }))
                    .put("fused", fusedRank ?: JSONObjectNull).put("inPrompt", inPrompt).put("reason", reason)
                    .put("lookAlikeInPrompt", lookAlike.size).put("ahead", org.json.JSONArray(ahead))
                    .put("prompt", org.json.JSONArray(promptLines))
                    .toString(),
            )
        }
        saveReport("quality_longdoc_fusion.txt")
        runCatching { File(context.filesDir, "quality_longdoc_fusion.jsonl").writeText(json.toString()) }
        assertTrue("no question was measured", json.isNotEmpty())
    }

    private val JSONObjectNull: Any get() = org.json.JSONObject.NULL

    private fun summarise(title: String, hits: List<Pair<Tagged, Boolean>>) {
        say("")
        say(title)
        fun line(name: String, rows: List<Pair<Tagged, Boolean>>) {
            val n = rows.size
            val ok = rows.count { it.second }
            val (lo, hi) = wilson(ok, n)
            say("  %-22s %3d/%-3d %5.1f%%   [%5.1f%% to %5.1f%%]".format(name, ok, n, if (n == 0) 0.0 else 100.0 * ok / n, 100 * lo, 100 * hi))
        }
        line("ALL", hits)
        Cut.values().forEach { c -> line("cut $c", hits.filter { it.first.located.cut == c }) }
        Position.values().forEach { p -> line("position $p", hits.filter { it.first.located.position == p }) }
        Script.values().forEach { s -> line("script $s (smoke if not LATIN)", hits.filter { it.first.q.doc.script == s }) }
        DocType.values().forEach { t -> line("type $t", hits.filter { it.first.q.doc.type == t }) }
    }

    private fun wilson(successes: Int, n: Int, z: Double = 1.96): Pair<Double, Double> {
        if (n == 0) return 0.0 to 1.0
        val p = successes.toDouble() / n
        val denominator = 1 + z * z / n
        val centre = (p + z * z / (2 * n)) / denominator
        val half = z * sqrt(p * (1 - p) / n + z * z / (4.0 * n * n)) / denominator
        return maxOf(0.0, centre - half) to minOf(1.0, centre + half)
    }

    @Test
    fun answersAreCorrect() = runBlocking {
        assumeTrue("model not downloaded on this device", harness.modelAvailable)
        val outcomes = OutcomeLog.forSet("longdoc", context)
        val rows = ArrayList<Pair<Tagged, Boolean>>()
        for (t in tagged) {
            val q = t.q
            val started = System.currentTimeMillis()
            val (retrieval, answer) = harness.answer(q.question)
            val case = q.toCase(t.located.cut)
            val problems = QualityHarness.judge(case, answer, harness.llm.notFoundMessage)
            outcomes.record(case, problems.isEmpty(), answer, retrieval.sources.map { it.filename }, problems, t.tags(), retrieval.evidence)
            rows.add(t to problems.isEmpty())
            say("${if (problems.isEmpty()) "PASS" else "FAIL"} (${(System.currentTimeMillis() - started) / 1000}s) ${t.located.cut ?: "NEAR_MISS"} ${t.located.position} ${q.question}\n      -> ${answer.trim().replace('\n', ' ')}" +
                if (problems.isEmpty()) "" else "\n      problems: $problems")
        }
        summarise("END-TO-END correct", rows)
        saveReport("quality_longdoc_answers.txt")
        assertTrue("no answers", rows.isNotEmpty())
    }

    companion object {
        private val harnessHolder = lazy {
            runBlocking { QualityHarness.create(InstrumentationRegistry.getInstrumentation().targetContext, LongDocs.docs.map { it.doc }) }
        }
        val harness: QualityHarness get() = harnessHolder.value

        /** The person's own setting for reading Devanagari from pictures; the test turns it on and puts it back. */
        private var devanagariBefore: Boolean? = null

        @JvmStatic
        @BeforeClass
        fun readDevanagari() {
            val ocr = OcrService(InstrumentationRegistry.getInstrumentation().targetContext)
            devanagariBefore = ocr.readsDevanagari()
            ocr.setReadsDevanagari(true)
        }

        @JvmStatic
        @AfterClass
        fun restoreDevanagari() {
            devanagariBefore?.let { OcrService(InstrumentationRegistry.getInstrumentation().targetContext).setReadsDevanagari(it) }
        }
    }
}
