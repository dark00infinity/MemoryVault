package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.date.IcuRelativeDates
import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.ml.facts.CandidateExtractor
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
class PointerReplyTest {

    private val values = mapOf(1 to "Rs 1,184.00", 2 to "20 Sep 2026")

    @Test
    fun `the format accepts a valid reply and nothing else`() {
        val pattern = Regex(PointerReply.PATTERN)
        assertTrue(pattern.matches("""{"found":true,"text":"Your closing balance is {1}.","value_ids":[1]}"""))
        assertTrue(pattern.matches("""{"found":false,"text":"","value_ids":[]}"""))
        assertTrue(pattern.matches("""{"found":true,"text":"Due on {2}, Rs {1}.","value_ids":[2,1]}"""))
        assertFalse("a digit typed by the model", pattern.matches("""{"found":true,"text":"Your August 2026 balance is {1}.","value_ids":[1]}"""))
        assertFalse("a tag copied as written in the prompt", pattern.matches("""{"found":true,"text":"It is [#1].","value_ids":[1]}"""))
        assertFalse("a value inside braces", pattern.matches("""{"found":true,"text":"You spent {2409333195116}.","value_ids":[1]}"""))
        assertFalse("a quote inside the text", pattern.matches("""{"found":true,"text":"He said "hi"","value_ids":[]}"""))
        assertFalse("not a boolean", pattern.matches("""{"found":"yes","text":"x","value_ids":[]}"""))
        assertFalse("a value written in the ids", pattern.matches("""{"found":true,"text":"x","value_ids":["Rs 5"]}"""))
    }

    @Test
    fun `a slot is written from the value of the saved text`() {
        val reply = PointerReply.parse("""{"found":true,"text":"Your closing balance is {1}, due {2}.","value_ids":[1,2]}""", values.keys)!!
        assertEquals("Your closing balance is Rs 1,184.00, due 20 Sep 2026.", PointerReply.fill(reply, values))
    }

    @Test
    fun `a currency written before the slot is not written twice`() {
        val reply = PointerReply.parse("""{"found":true,"text":"The total is Rs {1}, due {2}.","value_ids":[1,2]}""", values.keys)!!
        assertEquals("The total is Rs 1,184.00, due 20 Sep 2026.", PointerReply.fill(reply, values))
    }

    @Test
    fun `digits count as one token each in the estimate`() {
        assertEquals(10 + 0, PointerReply.estimatedTokens("1234567890"))
        assertEquals(3, PointerReply.estimatedTokens("abcdefghi"))
    }

    @Test
    fun `a reply that names a value that does not exist is refused`() {
        assertNull(PointerReply.parse("""{"found":true,"text":"x {9}","value_ids":[9]}""", values.keys))
        val reply = PointerReply.parse("""{"found":true,"text":"x {9}","value_ids":[1]}""", values.keys)!!
        assertNull("a slot without a value", PointerReply.fill(reply, values))
    }

    @Test
    fun `not found and unusable replies`() {
        assertFalse(PointerReply.parse("""{"found":false,"text":"","value_ids":[]}""", values.keys)!!.found)
        assertNull(PointerReply.parse("Sure, it is Rs 5.", values.keys))
        assertNull(PointerReply.parse("""{"found":"maybe","text":"","value_ids":[]}""", values.keys))
        val empty = PointerReply.parse("""{"found":true,"text":"","value_ids":[]}""", values.keys)!!
        assertNull("found with nothing to say", PointerReply.fill(empty, values))
    }

    @Test
    fun `the prompt tags every value and the tag numbers lead back to the text`() {
        val locales = listOf(Locale.ENGLISH)
        val extractor = CandidateExtractor(DateResolver(IcuRelativeDates(locales), locales))
        val builder = PromptBuilder(com.memoryvault.app.core.common.date.DateAnnotator(DateResolver(IcuRelativeDates(locales), locales), IcuRelativeDates(locales)))
        val chunk = Chunk(id = "c1", fileId = "f1", text = "Closing balance: Rs 1,184.00\nData used: 38.90 GB\nReference HL-884210", chunkIndex = 0)
        val result = builder.buildPointerPrompt("closing balance?", listOf(chunk), emptyList(), extractor, nowMillis = 1_790_000_000_000L)
        assertEquals(listOf("Rs 1,184.00", "38.90 GB", "HL-884210"), result.values.values.toList())
        assertTrue(result.prompt.contains("Rs 1,184.00 [#1]"))
        assertTrue(result.prompt.contains("38.90 GB [#2]"))
        assertTrue(result.prompt.contains("HL-884210 [#3]"))
        assertTrue(result.prompt.contains("Question: closing balance?"))
        assertNotNull(result.prompt.indexOf("<context>").takeIf { it >= 0 })
    }

    @Test
    fun `a number with a unit is a quantity`() {
        val locales = listOf(Locale.ENGLISH)
        val extractor = CandidateExtractor(DateResolver(IcuRelativeDates(locales), locales))
        val found = extractor.extract("Used 412 kWh this month, 38.90 GB of data and 30 days left. Chapter 12 starts at 10th.", 1_790_000_000_000L)
        assertEquals(listOf("412 kWh", "38.90 GB", "30 days"), found.filter { it.kind.name == "QUANTITY" }.map { it.text })
    }
}
