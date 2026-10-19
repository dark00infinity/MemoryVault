package com.memoryvault.app.quality

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Writes, for every question of a set, the text the app would hand the model (the retrieved chunks)
 * and what a right answer must contain, to contexts_<set>.json in the app's files folder. Used to try
 * other readers (such as an extractive question-answering model) on exactly the app's inputs, off the phone.
 * -e set english|locked|heldout
 */
@RunWith(AndroidJUnit4::class)
class ExportContextsTest {

    @Test
    fun export() = runBlocking<Unit> {
        val cases = when (set) {
            "locked" -> Locked.cases
            "heldout" -> HeldOut.cases
            else -> Corpus.cases
        }
        val out = JSONArray()
        for (case in cases) {
            val question = case.question.trim()
            val retrieval = harness.pipeline.retrieve(question)
            val dense = harness.store.search(question, topK = 20)
            // The same question with one pair of neighbouring letters swapped, to see how each search signal copes.
            val typo = typo(question, java.util.Random(question.hashCode().toLong()))
            val typoRetrieval = harness.pipeline.retrieve(typo)
            val typoDense = harness.store.search(typo, topK = 20)
            out.put(
                JSONObject()
                    .put("question", question)
                    .put("category", case.category)
                    .put("docs", JSONArray(case.docs.toList()))
                    .put("any", JSONArray(case.any))
                    .put("all", JSONArray(case.all))
                    .put("none", JSONArray(case.none))
                    .put("notFound", case.notFound)
                    .put("emptyDay", case.emptyDay)
                    .put("prompt", retrieval.augmentedPrompt)
                    .put("listing", retrieval.listing != null)
                    .put("dateNote", retrieval.dateNote ?: JSONObject.NULL)
                    .put("contexts", JSONArray(retrieval.chunks.map { JSONObject().put("id", it.id).put("source", it.fileId).put("text", it.text) }))
                    .put("dense", JSONArray(dense.map { it.chunkId }))
                    .put("typo", typo)
                    .put("typoFinal", JSONArray(typoRetrieval.chunks.map { it.id }))
                    .put("typoDense", JSONArray(typoDense.map { it.chunkId })),
            )
        }
        File(harness.context.filesDir, "contexts_$set.json").writeText(out.toString())
        // Every saved chunk, for trying other search signals off the phone.
        val chunks = JSONArray()
        for (chunk in harness.db.chunkDao().getChunksWithEmbeddings()) {
            chunks.put(JSONObject().put("id", chunk.id).put("file", chunk.fileId).put("text", chunk.text))
        }
        File(harness.context.filesDir, "chunks_$set.json").writeText(chunks.toString())
    }

    private fun typo(question: String, random: java.util.Random): String {
        val words = Regex("[A-Za-z]{5,}").findAll(question).toList()
        if (words.isEmpty()) return question
        val word = words[random.nextInt(words.size)]
        val at = word.range.first + 1 + random.nextInt(word.value.length - 2)
        val chars = question.toCharArray()
        val t = chars[at]; chars[at] = chars[at + 1]; chars[at + 1] = t
        return String(chars)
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
                when (set) {
                    "locked" -> QualityHarness.create(context, Locked.facts + Locked.distractors(160))
                    "heldout" -> QualityHarness.create(context, HeldOut.facts + HeldOut.distractors(150))
                    else -> QualityHarness.create(context, Corpus.docs)
                }
            }
        }
    }
}
