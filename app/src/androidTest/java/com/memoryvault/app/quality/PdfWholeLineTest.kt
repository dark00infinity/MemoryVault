package com.memoryvault.app.quality

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression test for the "missing letters" of round 2 (step R2.4): "Your health insurance premium is due on 29 Decembe." and
 * "You have coach B2, bert on the train." at commit c34f982.
 *
 * Cause: in the test PDFs (PdfFixtures.simple, Helvetica 22 pt from x = 60 on a 595 pt page) these two lines run past the
 * right edge of the page; by the font's widths the edge falls after "...Premium due 29 Decembe" and "...Coach B2, ber". At
 * c34f982 a PDF was only rendered and read by OCR, so the letters past the edge were not in the picture and the model
 * copied what was stored. From 239fb84 the text layer is read, but until 7b4232d the PDF reader's isolated process
 * crashed on start (it started the whole app), the text layer failed and the app fell back to OCR again.
 *
 * The test reads both items through the app's real PDF path and checks that the stored text holds the whole line, which
 * only the text layer gives. It fails if the text layer stops working and the app silently falls back to the picture.
 * No model needed; the collection is in memory.
 */
@RunWith(AndroidJUnit4::class)
class PdfWholeLineTest {

    @Test
    fun theTextLayerKeepsTheWholeLineOfAPdf() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val docs = Locked.facts.filter { it.name == "health_policy.pdf" || it.name == "train_ticket.pdf" }
        assertTrue("both items are in the locked set", docs.size == 2)
        val harness = QualityHarness.create(context, docs)
        for (doc in docs) {
            val stored = harness.db.chunkDao().getChunksForFile(doc.name).joinToString("\n") { it.text }
            // Every line of the item, as written, must be in what was stored.
            for (line in doc.pdfPages.flatten()) {
                assertTrue("${doc.name}: \"$line\" is not whole in the stored text:\n$stored", stored.contains(line))
            }
        }
    }
}
