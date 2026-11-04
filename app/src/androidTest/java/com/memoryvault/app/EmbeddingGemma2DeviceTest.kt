package com.memoryvault.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.ml.embedding.EmbedRole
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sqrt

/**
 * EmbeddingGemma 2 (text, 270M) through the LiteRT-LM embedding engine on the phone. Skipped unless the model is in the
 * app's files folder:
 *   adb push embeddinggemma-2-text-270m.litertlm /data/local/tmp/ && adb shell run-as com.memoryvault.app cp /data/local/tmp/embeddinggemma-2-text-270m.litertlm files/models/
 * Uses its own engine object and no database, so it does not touch the vault.
 */
@RunWith(AndroidJUnit4::class)
class EmbeddingGemma2DeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val model = File(context.filesDir, "models/embeddinggemma-2-text-270m.litertlm")

    private fun engine(dimension: Int = 768): TextEmbedderEngine {
        assumeTrue("model not on the phone: ${model.path}", model.exists())
        return TextEmbedderEngine(context).also {
            it.useModel(model)
            it.outputDimension = dimension
        }
    }

    private fun cosine(a: FloatArray, b: FloatArray): Double {
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        return dot / (sqrt(na) * sqrt(nb))
    }

    @Test
    fun vectorsHaveTheChosenLengthAndAreNormalised() {
        for (dimension in listOf(768, 256, 128)) {
            val vector = engine(dimension).embed("The electricity bill is due on 20 September.", EmbedRole.DOCUMENT)!!
            assertEquals(dimension, vector.size)
            assertEquals("normalised", 1.0, sqrt(vector.sumOf { (it * it).toDouble() }), 0.02)
        }
    }

    @Test
    fun aQuestionIsCloserToItsAnswerThanToAnUnrelatedText() {
        val e = engine()
        val question = e.embed("When is my electricity bill due?", EmbedRole.QUERY)!!
        val answer = e.embed("Sunrise Power bill. Amount Rs 1,284.50. Due date: 20 September 2026.", EmbedRole.DOCUMENT)!!
        val other = e.embed("Dal tadka: boil toor dal for 20 minutes, temper with cumin and garlic.", EmbedRole.DOCUMENT)!!
        val near = cosine(question, answer)
        val far = cosine(question, other)
        Log.i("EMBED2", "question~answer $near, question~recipe $far")
        assertTrue("answer $near should be closer than recipe $far", near > far + 0.05)
    }

    @Test
    fun aLongTextIsNotRefused() {
        val e = engine()
        val long = (1..400).joinToString(" ") { "Row $it: UPI payment reference ${1000000 + it * 37} amount Rs ${it * 13}.50 balance Rs ${90000 - it * 7}.25." }
        val started = System.nanoTime()
        val vector = e.embed(long, EmbedRole.DOCUMENT)
        Log.i("EMBED2", "long text of ${long.length} characters: ${(System.nanoTime() - started) / 1_000_000} ms, vector ${vector?.size}")
        assertNotNull("a text far over 512 tokens must still get a vector", vector)
    }

    @Test
    fun shortTextsAreFast() {
        val e = engine()
        e.embed("warm up")
        val started = System.nanoTime()
        repeat(20) { e.embed("Cult gym membership, annual plan Rs 14,999, valid till 14 February.", EmbedRole.DOCUMENT) }
        val each = (System.nanoTime() - started) / 20 / 1_000_000
        Log.i("EMBED2", "short text: $each ms each")
        assertTrue("$each ms per text is slower than expected", each < 2000)
    }
}
