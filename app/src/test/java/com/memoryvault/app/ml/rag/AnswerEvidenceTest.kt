package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.testing.TestDates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * Answers are checked against the saved text the model was given, not against the whole prompt: the instructions carry
 * worked examples ("Rs 20,000", "(3 days ago)") and today's date, and a small model that copies one of those must be caught.
 */
class AnswerEvidenceTest {

    private val promptBuilder = TestDates.promptBuilder()
    private val now = TestDates.at(2026, Calendar.OCTOBER, 28)

    private val memory = MemoryItem(
        id = "f1",
        filename = "rent_receipt.txt",
        title = "Rent receipt",
        uploadDate = TestDates.at(2026, Calendar.OCTOBER, 2),
        modifiedDate = 0,
        mimeType = "text/plain",
        size = 100,
        type = MemoryType.TEXT,
        status = MemoryStatus.READY,
        userNote = "landlord is Mr Sharma, flat 4B",
    )
    private val chunk = Chunk(id = "c1", text = "Monthly rent paid to Mr Sharma: Rs 18,500.", fileId = "f1", chunkIndex = 0)
    private val question = "how much is my rent"

    private val prompt = promptBuilder.buildPrompt(question, listOf(chunk), listOf(memory), nowMillis = now)
    private val evidence = promptBuilder.buildEvidence(question, listOf(chunk), listOf(memory), nowMillis = now)

    @Test
    fun `the instructions hold values that are not in the saved text`() {
        // The premise of these tests: if the prompt ever loses these, the checks below prove less.
        assertTrue(prompt.contains("Rs 20,000"))
        assertTrue(prompt.contains("3 days ago"))
        assertTrue(prompt.contains("28 October 2026"))
    }

    @Test
    fun `evidence is the end of the prompt the model reads`() {
        assertTrue(prompt.endsWith(evidence))
        assertTrue(evidence.contains("Rs 18,500"))
        assertTrue(evidence.contains("flat 4B"))
        assertTrue(evidence.endsWith("Question: $question"))
    }

    @Test
    fun `evidence leaves out the instructions and today's date`() {
        assertFalse(evidence.contains("Rs 20,000"))
        assertFalse(evidence.contains("Today is"))
        assertFalse(evidence.contains("Answer the question"))
    }

    @Test
    fun `a value from the saved text or a note is supported`() {
        assertTrue(AnswerVerifier.isSupported("Your rent is Rs 18,500.", evidence))
        assertTrue(AnswerVerifier.isSupported("Your landlord Mr Sharma lives in flat 4B.", evidence))
    }

    @Test
    fun `a value copied from a worked example is rejected`() {
        assertEquals(listOf("20000"), AnswerVerifier.unsupportedValues("Your rent is Rs 20,000.", evidence))
        assertFalse(AnswerVerifier.isSupported("You paid it 3 days ago.", evidence))
    }

    @Test
    fun `today's date is not evidence for a saved value`() {
        assertFalse(AnswerVerifier.isSupported("Your rent is due on 28 October.", evidence))
    }

    @Test
    fun `the old check against the whole prompt accepted the copied values`() {
        // Documents the bug this guards against.
        assertTrue(AnswerVerifier.isSupported("Your rent is Rs 20,000.", prompt))
    }

    @Test
    fun `evidence cut from a prompt matches the evidence built directly`() {
        assertEquals(evidence, AnswerVerifier.evidenceIn(prompt))
    }

    @Test
    fun `a period note is evidence`() {
        val note = promptBuilder.nothingSavedNote(TestDates.at(2026, Calendar.OCTOBER, 12, 0)..TestDates.at(2026, Calendar.OCTOBER, 12, 23))
        val withNote = promptBuilder.buildEvidence("what did I save on 12 oct", emptyList(), emptyList(), note, now)
        assertTrue(AnswerVerifier.isSupported("Nothing was saved on 12 Oct 2026.", withNote))
    }

    @Test
    fun `a prompt without context falls back to the question`() {
        val bare = promptBuilder.buildPrompt("is my bill 9600", emptyList(), emptyList(), nowMillis = now)
        assertEquals("Question: is my bill 9600", AnswerVerifier.evidenceIn(bare))
    }
}
