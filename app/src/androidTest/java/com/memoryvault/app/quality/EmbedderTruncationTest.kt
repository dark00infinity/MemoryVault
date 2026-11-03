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
        val model = File(context.filesDir, "models/${EmbeddingModelCatalog.FILE_NAME}")
        Assume.assumeTrue("the search model is not downloaded (${model.path})", model.exists() && model.length() == EmbeddingModelCatalog.SIZE_BYTES)
        val engine = TextEmbedderEngine(context).apply { useModel(model) }

        val out = File(context.getExternalFilesDir(null), "truncation.csv")
        val csv = StringBuilder("id,group,fullChars,prefixChars,cosine\n")
        for (sample in samples()) {
            val full = engine.embed(sample.text)
            if (full == null) {
                csv.append("${sample.id},${sample.group},${sample.text.length},0,NULL\n")
                continue
            }
            for (prefix in PREFIXES) {
                val shown = if (prefix >= sample.text.length) sample.text else sample.text.take(prefix)
                val vector = engine.embed(shown)
                csv.append("${sample.id},${sample.group},${sample.text.length},${shown.length},${vector?.let { cosine(full, it) } ?: "NULL"}\n")
            }
        }

        // The error case: what the engine does with far more text than any chunk holds.
        val huge = samples().filter { it.group == "prose" }.joinToString("\n") { it.text }.repeat(10).take(10_000)
        val hugeVector = engine.embed(huge)
        csv.append("huge-10000,error-case,${huge.length},${huge.length},${if (hugeVector == null) "NULL" else "OK"}\n")
        Log.i(TAG, "10,000 characters -> ${if (hugeVector == null) "NO VECTOR (long chunks would be stored with the hash stand-in)" else "a vector of ${hugeVector.size}"}")

        out.writeText(csv.toString())
        Log.i(TAG, "wrote ${out.path}")
    }

    private fun samples(): List<Sample> {
        val docs = Locked.facts + HeldOut.facts
        val texts = docs.map { it.name to docText(it) }.filter { it.second.length >= 120 }
        val grouped = texts.groupBy { group(it.second) }
        val single = grouped.flatMap { (group, items) -> items.take(18).map { Sample(it.first, group, it.second) } }.take(50)
        // Items are short; stack several of one group to get texts as long as the largest chunks.
        val stacked = grouped.flatMap { (group, items) ->
            (0 until 4).map { i ->
                val picked = items.drop(i * 3).take(14).ifEmpty { items }
                Sample("stack-$group-$i", group, picked.joinToString("\n") { it.second }.take(4_200))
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
        val PREFIXES = listOf(250, 500, 750, 1_000, 1_500, 2_000, 3_000, 4_000)
    }
}
