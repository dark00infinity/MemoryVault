package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoAnswerDetectorTest {

    private fun run(vararg tokens: String): Pair<String, Boolean> {
        val detector = NoAnswerDetector()
        val shown = StringBuilder()
        tokens.forEach { shown.append(detector.accept(it)) }
        shown.append(detector.finish())
        return shown.toString() to detector.matched
    }

    @Test
    fun `the marker in one piece is recognised and hidden`() {
        assertEquals("" to true, run("NO_ANSWER"))
    }

    @Test
    fun `the marker split across pieces is recognised and hidden`() {
        assertEquals("" to true, run("NO", "_", "ANS", "WER"))
        assertEquals("" to true, run("N", "O", "_", "A", "N", "S", "W", "E", "R"))
    }

    @Test
    fun `leading whitespace before the marker is ignored`() {
        assertEquals("" to true, run("\n", "  NO_ANSWER"))
    }

    @Test
    fun `trailing text after the marker is dropped`() {
        assertEquals("" to true, run("NO_ANSWER", ".", " Sorry"))
    }

    @Test
    fun `an ordinary answer is passed through unchanged`() {
        assertEquals("Amount due: Rs 1,284.50" to false, run("Amount", " due:", " Rs", " 1,284.50"))
    }

    @Test
    fun `an answer that starts like the marker is released intact`() {
        assertEquals("NOT sure about this" to false, run("NO", "T sure", " about this"))
    }

    @Test
    fun `a reply that stops part way through the marker is released`() {
        assertEquals("NO_ANS" to false, run("NO_", "ANS"))
    }

    @Test
    fun `an empty reply gives nothing`() {
        assertEquals("" to false, run())
        assertEquals("" to false, run("", ""))
    }

    @Test
    fun `text after the decision is not held back`() {
        val detector = NoAnswerDetector()
        assertEquals("Hel", detector.accept("Hel")) // cannot become the marker, so released at once
        assertEquals("lo there", detector.accept("lo there"))
        assertEquals("", detector.finish())
        assertFalse(detector.matched)
    }

    @Test
    fun `lower case is not the marker`() {
        assertEquals("no_answer" to false, run("no_answer"))
    }
}

class ExtractiveAnswererTest {

    private fun chunk(text: String, file: String = "f") = Chunk(text = text, fileId = file, chunkIndex = 0)

    private val chunks = listOf(
        chunk("Aman is my friend from college. He lives in Pune and works at a bakery."),
        chunk("Hotel Lakeview booking confirmation. Check-in 3 November. Two nights. Total 9,600 rupees."),
        chunk("ELECTRICITY BILL\nSunrise Power Company\nAccount number: 4821 7733\nAmount due: Rs 1,284.50\nDue date: 12 October 2026"),
    )

    @Test
    fun `finds the sentence that answers the question`() {
        assertEquals(
            "Aman is my friend from college.",
            ExtractiveAnswerer.bestSentence("who is Aman", chunks),
        )
    }

    @Test
    fun `picks a line of recognised text`() {
        assertEquals("Amount due: Rs 1,284.50", ExtractiveAnswerer.bestSentence("what amount is due", chunks))
    }

    @Test
    fun `a question about something that is not there finds nothing`() {
        assertNull(ExtractiveAnswerer.bestSentence("what is my passport number", chunks))
    }

    @Test
    fun `a word that is missing counts against the match`() {
        assertNull(ExtractiveAnswerer.bestSentence("who is Deepak", chunks))
    }

    @Test
    fun `no chunks or an empty question finds nothing`() {
        assertNull(ExtractiveAnswerer.bestSentence("who is Aman", emptyList()))
        assertNull(ExtractiveAnswerer.bestSentence("", chunks))
        assertNull(ExtractiveAnswerer.bestSentence("   ", chunks))
    }

    @Test
    fun `punctuation only text gives nothing`() {
        assertNull(ExtractiveAnswerer.bestSentence("who is Aman", listOf(chunk("... --- ???"))))
    }

    @Test
    fun `works for another script`() {
        val hindi = listOf(chunk("बिजली का बिल जमा करना है। अमन मेरा दोस्त है।"))
        val answer = ExtractiveAnswerer.bestSentence("अमन दोस्त है", hindi)
        assertNotNull(answer)
        assertTrue(answer!!.contains("अमन"))
    }

    @Test
    fun `matching is by whole word not by letters inside a word`() {
        assertNull(ExtractiveAnswerer.bestSentence("who is Ama", chunks))
    }

    @Test
    fun `case does not matter`() {
        assertNotNull(ExtractiveAnswerer.bestSentence("WHO IS AMAN", chunks))
    }

    @Test
    fun `a large amount of text is handled quickly`() {
        val many = (1..2_000).map { chunk("Filler sentence number $it about nothing. Another one follows here.") }
        val start = System.nanoTime()
        ExtractiveAnswerer.bestSentence("where is the filler", many)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 5_000)
    }

    // Text read from a screenshot: no sentences, and the name of a thing is far from its price.
    private val listing = chunk(
        "T S Spinny A60 2023 Maruti Suzuki Grand Vitara Alpha Plus Dual Tone Intelligent Hybrid eCVT 37K km Hybrid - " +
            "Automatic Assured High quality, less driven Spinny Car Hub, Gaur City, Noida Valid for 1 day Car price 12.4 Lakh",
    )

    @Test
    fun `a passage with the asked words is found in text without sentences`() {
        val passage = ExtractiveAnswerer.bestPassage(listOf("grand", "vitara", "price"), listOf(chunk("Booking for the train"), listing))
        assertNotNull(passage)
        assertTrue(passage!!.contains("Grand Vitara"))
        assertTrue(passage.contains("12.4 Lakh"))
    }

    @Test
    fun `a passage needs two of the asked words`() {
        assertNull(ExtractiveAnswerer.bestPassage(listOf("netflix", "password"), listOf(listing)))
    }

    @Test
    fun `a single asked word is enough when it is the only one`() {
        assertNotNull(ExtractiveAnswerer.bestPassage(listOf("vitara"), listOf(listing)))
    }

    @Test
    fun `no words or no text give no passage`() {
        assertNull(ExtractiveAnswerer.bestPassage(emptyList(), listOf(listing)))
        assertNull(ExtractiveAnswerer.bestPassage(listOf("vitara"), emptyList()))
    }
}
