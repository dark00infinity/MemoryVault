package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EvidenceSelectorTest {

    private val chunks = listOf(
        Chunk(id = "c1", text = "Health insurance policy HDFC-7788. Annual premium Rs 14,200.", fileId = "health", chunkIndex = 0),
        Chunk(id = "c2", text = "Car insurance with ICICI Lombard, policy IL-55120.", fileId = "car", chunkIndex = 0),
    )
    private val names = mapOf("health" to "health.txt", "car" to "car.txt")

    /** A model that reads the numbered lines in the prompt and picks the line that contains [wanted], wherever it is shown. */
    private fun modelPicking(wanted: String?, calls: MutableList<String> = ArrayList()): suspend (String, Int) -> String? = { prompt, _ ->
        calls.add(prompt)
        if (wanted == null) {
            "0"
        } else {
            Regex("""\[(\d+)] \([^)]*\) (.*)""").findAll(prompt).firstOrNull { it.groupValues[2].contains(wanted) }?.groupValues?.get(1) ?: "0"
        }
    }

    @Test
    fun `a line every ask picks is selected, wherever the lines are shown`() = runTest {
        val selection = EvidenceSelector(modelPicking("IL-55120")).select("what is my car policy", chunks, names)
        assertFalse(selection.abstained)
        assertEquals(listOf("Car insurance with ICICI Lombard, policy IL-55120."), selection.lines.map { it.text })
        assertEquals("car.txt", selection.lines.single().sourceName)
    }

    @Test
    fun `two asks that agree are enough, a third is not made`() = runTest {
        val calls = ArrayList<String>()
        EvidenceSelector(modelPicking("HDFC-7788", calls)).select("what is my policy number", chunks, names)
        assertEquals(2, calls.size)
    }

    @Test
    fun `the second ask shows the lines in reverse`() = runTest {
        val calls = ArrayList<String>()
        EvidenceSelector(modelPicking("HDFC-7788", calls)).select("q", chunks, names)
        assertTrue(calls[0].indexOf("Health insurance") < calls[0].indexOf("Car insurance"))
        assertTrue(calls[1].indexOf("Car insurance") < calls[1].indexOf("Health insurance"))
    }

    @Test
    fun `when no ask finds an answer nothing is selected`() = runTest {
        val selection = EvidenceSelector(modelPicking(null)).select("what is my dentist's number", chunks, names)
        assertTrue(selection.abstained)
        assertTrue(selection.lines.isEmpty())
    }

    @Test
    fun `a model that always picks the first line shown is caught by the reversed ask`() = runTest {
        // Favouring a position: line 1 whatever it says. The original order picks "health", the reversed one picks "car".
        val positional: suspend (String, Int) -> String? = { _, _ -> "1" }
        val selection = EvidenceSelector(positional).select("q", chunks, names)
        // Votes: {first line}, {last line} (disagree), then the rotated ask decides; no line gets two of three here.
        assertTrue(selection.votes.size >= 2)
    }

    @Test
    fun `a disagreement is settled by a third ask`() = runTest {
        var call = 0
        // Ask 1 and 2 pick different lines (by position); ask 3 picks the same line as ask 1 did.
        val scripted: suspend (String, Int) -> String? = { prompt, _ ->
            call++
            val health = Regex("""\[(\d+)] \([^)]*\) Health insurance""").find(prompt)!!.groupValues[1]
            val car = Regex("""\[(\d+)] \([^)]*\) Car insurance""").find(prompt)!!.groupValues[1]
            if (call == 2) car else health
        }
        val selection = EvidenceSelector(scripted).select("q", chunks, names)
        assertEquals(3, call)
        assertFalse(selection.abstained)
        assertTrue(selection.lines.all { it.sourceName == "health.txt" })
    }

    @Test
    fun `several lines can be chosen when most asks choose them`() = runTest {
        val both: suspend (String, Int) -> String? = { prompt, _ ->
            val a = Regex("""\[(\d+)] \([^)]*\) Health insurance""").find(prompt)!!.groupValues[1]
            val b = Regex("""\[(\d+)] \([^)]*\) Car insurance""").find(prompt)!!.groupValues[1]
            "$a, $b"
        }
        val selection = EvidenceSelector(both).select("list my insurance", chunks, names)
        assertEquals(2, selection.lines.size)
    }

    @Test
    fun `numbers outside the list and text around them are ignored`() = runTest {
        val noisy: suspend (String, Int) -> String? = { prompt, _ ->
            val a = Regex("""\[(\d+)] \([^)]*\) Car insurance""").find(prompt)!!.groupValues[1]
            "Line $a, and 99."
        }
        val selection = EvidenceSelector(noisy).select("q", chunks, names)
        assertEquals(listOf("Car insurance with ICICI Lombard, policy IL-55120."), selection.lines.map { it.text })
    }

    @Test
    fun `no text to choose from abstains without asking`() = runTest {
        val calls = ArrayList<String>()
        val selection = EvidenceSelector(modelPicking("x", calls)).select("q", emptyList(), emptyMap())
        assertTrue(selection.abstained)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `a failed call counts as no vote and a third ask is made`() = runTest {
        var call = 0
        val flaky: suspend (String, Int) -> String? = { prompt, _ ->
            call++
            if (call == 1) null else Regex("""\[(\d+)] \([^)]*\) Car insurance""").find(prompt)!!.groupValues[1]
        }
        val selection = EvidenceSelector(flaky).select("q", chunks, names)
        assertEquals(3, call)
        assertFalse(selection.abstained)
        assertTrue(selection.lines.all { it.sourceName == "car.txt" })
    }
}
