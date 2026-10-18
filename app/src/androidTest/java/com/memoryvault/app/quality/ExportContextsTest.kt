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
            val retrieval = harness.pipeline.retrieve(case.question.trim())
            val names = retrieval.chunks.map { it.fileId }.distinct().associateWith { it }
            out.put(
                JSONObject()
                    .put("question", case.question.trim())
                    .put("category", case.category)
                    .put("docs", JSONArray(case.docs.toList()))
                    .put("any", JSONArray(case.any))
                    .put("all", JSONArray(case.all))
                    .put("none", JSONArray(case.none))
                    .put("notFound", case.notFound)
                    .put("emptyDay", case.emptyDay)
                    .put("listing", retrieval.listing != null)
                    .put("dateNote", retrieval.dateNote ?: JSONObject.NULL)
                    .put(
                        "contexts",
                        JSONArray(retrieval.chunks.map { JSONObject().put("source", names[it.fileId]).put("text", it.text) }),
                    ),
            )
        }
        File(harness.context.filesDir, "contexts_$set.json").writeText(out.toString())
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
