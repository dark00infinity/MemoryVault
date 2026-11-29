package com.memoryvault.app.ml.facts

import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.date.IcuRelativeDates
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FactExtractorTest {

    private val locales = listOf(Locale.ENGLISH)
    private val candidates = CandidateExtractor(DateResolver(IcuRelativeDates(locales), locales))
    private val now = 1_790_000_000_000L

    private val bill = "Sunrise Power bill. Consumer account HL-884210. Amount due: Rs 3,418.50. Due date: 20 Sep 2026."

    private fun extractor(reply: (String) -> String?) = FactExtractor(candidates) { prompt, _ -> reply(prompt) }

    @Test
    fun `the reply format accepts a valid reply and nothing else`() {
        val pattern = Regex(FactVocabulary.REPLY_PATTERN)
        assertTrue(pattern.matches("""{"doc_type":"bill","facts":[{"role":"due_date","value_id":3},{"role":"amount_due","value_id":2}]}"""))
        assertTrue(pattern.matches("""{"doc_type":"note","facts":[]}"""))
        assertFalse("a role that is not in the list", pattern.matches("""{"doc_type":"bill","facts":[{"role":"colour","value_id":3}]}"""))
        assertFalse("a document type that is not in the list", pattern.matches("""{"doc_type":"letter","facts":[]}"""))
        assertFalse("a value written by the model", pattern.matches("""{"doc_type":"bill","facts":[{"role":"amount_due","value_id":"Rs 5"}]}"""))
        assertFalse("an extra field", pattern.matches("""{"doc_type":"bill","facts":[],"note":"x"}"""))
    }

    @Test
    fun `the values are copied from the text, never written by the model`() = runBlocking {
        val all = candidates.extract(bill, now)
        val id = { text: String -> all.first { it.text == text }.id }
        val reply = """{"doc_type":"bill","facts":[{"role":"account_number","value_id":${id("HL-884210")}},""" +
            """{"role":"amount_due","value_id":${id("Rs 3,418.50")}},{"role":"due_date","value_id":${id("20 Sep 2026")}}]}"""
        val result = extractor { reply }.extract(bill, now)!!
        assertEquals("bill", result.docType)
        assertEquals(listOf("account_number" to "HL-884210", "amount_due" to "Rs 3,418.50", "due_date" to "20 Sep 2026"), result.facts.map { it.role to it.candidate.text })
        for (f in result.facts) assertEquals(f.candidate.text, bill.substring(f.candidate.start, f.candidate.end))
        assertEquals(341850L, result.facts.single { it.role == "amount_due" }.candidate.normalized)
    }

    @Test
    fun `a reply that names a value that does not exist is dropped`() = runBlocking {
        val result = extractor { """{"doc_type":"bill","facts":[{"role":"due_date","value_id":99}]}""" }.extract(bill, now)!!
        assertTrue(result.facts.isEmpty())
        assertEquals("other", result.docType)
    }

    @Test
    fun `a reply that is not JSON is dropped without failing`() = runBlocking {
        val result = extractor { "Sure! The due date is 20 Sep 2026." }.extract(bill, now)!!
        assertTrue(result.facts.isEmpty())
    }

    @Test
    fun `the role other is not kept`() = runBlocking {
        val first = candidates.extract(bill, now).first().id
        val result = extractor { """{"doc_type":"bill","facts":[{"role":"other","value_id":$first}]}""" }.extract(bill, now)!!
        assertTrue(result.facts.isEmpty())
        assertEquals("bill", result.docType)
    }

    @Test
    fun `without a model nothing is extracted`() = runBlocking {
        assertNull(extractor { null }.extract(bill, now))
    }

    @Test
    fun `a text with no values needs no call`() = runBlocking {
        var calls = 0
        val result = extractor { calls++; null }.extract("Buy oat milk and printer paper.", now)!!
        assertEquals(0, calls)
        assertTrue(result.facts.isEmpty())
    }

    @Test
    fun `the prompt shows the text and the numbered values and asks only for roles`() {
        val all = candidates.extract(bill, now)
        val prompt = extractor { null }.prompt(bill, all)
        assertTrue(prompt.contains("<text>"))
        assertTrue(prompt.contains("[${all.first { it.text == "Rs 3,418.50" }.id}] amount: Rs 3,418.50"))
        assertTrue(prompt.contains("Reply only with JSON"))
        assertFalse(prompt.contains("write the value"))
    }

    @Test
    fun `a long text is read in windows and the most common document type wins`() = runBlocking {
        val long = (1..40).joinToString("\n") { "Line $it: reference REF-${1000 + it} amount Rs ${it}00.50 paid." }
        var calls = 0
        val types = listOf("bank", "bill", "bank", "bank", "bill", "bank")
        val result = extractor { prompt ->
            val type = types[calls++ % types.size]
            """{"doc_type":"$type","facts":[]}"""
        }.extract(long, now)!!
        assertTrue("several windows: $calls", calls > 1)
        assertEquals("bank", result.docType)
        assertNotNull(result.candidates.firstOrNull())
    }

    @Test
    fun `parse checks the type, the role and the number`() {
        val ok = FactExtractor.parse("""{"doc_type":"ticket","facts":[{"role":"start_time","value_id":2}]}""", setOf(1, 2))
        assertEquals(FactReply("ticket", listOf("start_time" to 2)), ok)
        assertNull(FactExtractor.parse("""{"doc_type":"ticket","facts":[{"role":"start_time","value_id":3}]}""", setOf(1, 2)))
        assertNull(FactExtractor.parse("""{"doc_type":"ticket","facts":[{"role":"colour","value_id":1}]}""", setOf(1)))
        assertNull(FactExtractor.parse("""{"doc_type":"spaceship","facts":[]}""", setOf(1)))
        assertNull(FactExtractor.parse("not json", setOf(1)))
    }
}
