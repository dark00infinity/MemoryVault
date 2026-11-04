package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import com.memoryvault.app.ml.model.EmbeddingModelCatalog
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sqrt

/**
 * Does the downloaded search model read the whole of a long chunk? MediaPipe documents a limit of 512 tokens for
 * EmbeddingGemma, and the chunker makes chunks of up to about 2,000 characters (more with the prepended overlap).
 *
 * For about 50 texts from the locked and held-out collections (bills, receipts, IDs, Hindi items, prose), plus longer
 * texts made by stacking items of the same group, this embeds the whole text and its first 250, 500 ... 4,000
 * characters and writes the cosine of each prefix to the full text's vector to truncation.csv in the app's external
 * files folder (/sdcard/Android/data/com.memoryvault.app/files/truncation.csv). A curve that reaches about 1.0 well
 * before the end of the text means the tail is ignored.
 *
 * It also embeds one 10,000-character text. If the engine returns nothing for it, long chunks are saved with the
 * trigram-hash stand-in (EmbeddingService.FALLBACK_MODEL_ID) and kept out of the index, which is worse than truncation.
 *
 * Needs the downloaded model (files/models/embedding_gemma.task); skipped with a message when it is not there.
 *   adb shell am instrument -w -e class com.memoryvault.app.quality.EmbedderTruncationTest \
 *     com.memoryvault.app.test/androidx.test.runner.AndroidJUnitRunner
 *   adb pull /sdcard/Android/data/com.memoryvault.app/files/truncation.csv
 */
@RunWith(AndroidJUnit4::class)
class EmbedderTruncationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private data class Sample(val id: String, val group: String, val text: String)

    @Test
    fun truncationCurves() {
        val model = File(context.filesDir, "models/${EmbeddingModelCatalog.LEGACY_FILE_NAME}")
        Assume.assumeTrue("the search model is not downloaded (${model.path})", model.exists() && model.length() == EmbeddingModelCatalog.LEGACY_SIZE_BYTES)
        val engine = TextEmbedderEngine(context).apply { useModel(model) }

        val out = File(context.getExternalFilesDir(null), "truncation.csv")
        val csv = StringBuilder("id,group,fullChars,prefixChars,cosine\n")
        for (sample in samples()) {
            val full = engine.embed(sample.text)
            if (full == null) {
                csv.append("${sample.id},${sample.group},${sample.text.length},${sample.text.length},NULL\n")
            }
            // The cosine to the whole text when it has a vector; otherwise only whether each prefix has one (OK / NULL).
            for (prefix in PREFIXES) {
                val shown = if (prefix >= sample.text.length) sample.text else sample.text.take(prefix)
                val vector = engine.embed(shown)
                val value = when {
                    vector == null -> "NULL"
                    full == null -> "OK"
                    else -> cosine(full, vector).toString()
                }
                csv.append("${sample.id},${sample.group},${sample.text.length},${shown.length},$value\n")
            }
        }

        // The error case: what the engine does with far more text than any chunk holds. Probed at several lengths of
        // ordinary prose and of digit-heavy text to find where it stops returning a vector.
        val pool = samples().filter { it.group == "prose" }.joinToString("\n") { it.text }.let { base -> generateSequence(base) { it }.take(40).joinToString("\n") }
        val numericPool = samples().filter { it.group == "numeric" }.joinToString("\n") { it.text }.let { base -> generateSequence(base) { it }.take(80).joinToString("\n") }
        for ((label, source) in listOf("prose" to pool, "numeric" to numericPool)) {
            for (length in listOf(1_500, 2_000, 2_500, 3_000, 4_000, 5_000, 6_000, 8_000, 10_000)) {
                val text = source.take(length)
                val vector = engine.embed(text)
                csv.append("limit-$label-$length,limit-$label,${text.length},${text.length},${if (vector == null) "NULL" else "OK"}\n")
                Log.i(TAG, "$label $length characters -> ${if (vector == null) "NO VECTOR (a chunk this long would be stored with the hash stand-in)" else "a vector of ${vector.size}"}")
            }
        }

        out.writeText(csv.toString())
        Log.i(TAG, "wrote ${out.path}")
    }

    /**
     * The engine rejects a text of more than 512 tokens ("Input text is too long"). Does one rejection leave it unable
     * to embed the short texts that follow?
     */
    @Test
    fun anOverlongTextDoesNotBreakTheEmbedder() {
        val model = File(context.filesDir, "models/${EmbeddingModelCatalog.LEGACY_FILE_NAME}")
        Assume.assumeTrue("the search model is not downloaded (${model.path})", model.exists())
        val engine = TextEmbedderEngine(context).apply { useModel(model) }
        val short = "Electricity bill Rs 1,284.50 due 5 December"
        val long = "Electricity bill Rs 1,284.50 due 5 December. ".repeat(80)
        val before = engine.embed(short) != null
        val rejected = engine.embed(long) == null
        val after = engine.embed(short) != null
        val afterAgain = engine.embed(short) != null
        Log.i(TAG, "short before=$before, long rejected=$rejected, short after=$after, short after again=$afterAgain")
        org.junit.Assert.assertTrue("the short text must embed before", before)
        org.junit.Assert.assertTrue("the long text is rejected (512 token limit)", rejected)
        org.junit.Assert.assertTrue("after a rejection the embedder must still work", after && afterAgain)
    }

    /** With the option on, a text over the limit is embedded from its beginning instead of getting no vector. */
    @Test
    fun aLongTextCanBeEmbeddedFromItsBeginning() {
        val model = File(context.filesDir, "models/${EmbeddingModelCatalog.LEGACY_FILE_NAME}")
        Assume.assumeTrue("the search model is not downloaded (${model.path})", model.exists())
        val engine = TextEmbedderEngine(context).apply { useModel(model); truncateLongText = true }
        val sentence = "The electricity bill for the Pune flat is Rs 1,284.50 and it is due on 5 December. "
        val long = sentence.repeat(60) // about 5,000 characters, far over 512 tokens
        val started = System.currentTimeMillis()
        val vector = engine.embed(long)
        Log.i(TAG, "long text embedded=${vector != null} in ${System.currentTimeMillis() - started} ms")
        org.junit.Assert.assertNotNull("the long text should get a vector from its beginning", vector)
        // It is about the same as the vector of a short piece of the same text.
        val head = engine.embed(sentence.repeat(8))!!
        val similarity = cosine(vector!!, head)
        Log.i(TAG, "similarity to the first 8 sentences: $similarity")
        org.junit.Assert.assertTrue("similarity $similarity", similarity > 0.9)
        // And the engine still works for the next short text.
        org.junit.Assert.assertNotNull(engine.embed("Passport renewal appointment"))
    }

    private fun samples(): List<Sample> {
        val docs = Locked.facts + HeldOut.facts + Locked.distractors(60) + HeldOut.distractors(60)
        val texts = docs.map { it.name to docText(it) }.filter { it.second.length >= 120 }
        val grouped = texts.groupBy { group(it.second) }
        val single = grouped.flatMap { (group, items) -> items.take(18).map { Sample(it.first, group, it.second) } }.take(50)
        // Items are short; stack items of one group (going round again if there are too few) to get texts as long as
        // the largest chunks, starting at a different place for each of the six variants.
        val stacked = grouped.flatMap { (group, items) ->
            (0 until 6).map { i ->
                val text = StringBuilder()
                var at = i * 5
                while (text.length < 4_200) {
                    text.append(items[at % items.size].second).append('\n')
                    at++
                }
                Sample("stack-$group-$i", group, text.toString().take(4_200))
            }
        }
        return single + stacked
    }

    private fun docText(doc: Doc): String =
        (doc.lines + doc.pdfPages.flatten() + doc.note.takeIf { it.isNotBlank() }.let { listOfNotNull(it) }).joinToString("\n")

    /** Hindi (Devanagari), digit-heavy text such as bills and IDs, or prose. */
    private fun group(text: String): String = when {
        text.count { it.code in 0x0900..0x097F } > text.length / 10 -> "hindi"
        text.count { it.isDigit() } > text.length / 8 -> "numeric"
        else -> "prose"
    }

    private fun cosine(a: FloatArray, b: FloatArray): Double {
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return dot / (sqrt(na) * sqrt(nb))
    }

    private companion object {
        const val TAG = "TRUNCATION"
        val PREFIXES = listOf(250, 500, 750, 1_000, 1_100, 1_200, 1_250, 1_300, 1_350, 1_400, 1_450, 1_500, 2_000, 3_000, 4_000)
    }
}
