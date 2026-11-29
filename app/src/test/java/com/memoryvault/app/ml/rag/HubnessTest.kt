package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HubnessTest {

    private fun chunk(id: String, file: String = id) = Chunk(id = id, text = id, fileId = file, chunkIndex = 0)

    private fun ask(hubness: Hubness, count: Int, hub: String? = null, hubEvery: Int = 1) {
        for (i in 1..count) {
            val ids = mutableListOf("c$i") // an ordinary result: a different chunk each time
            if (hub != null && i % hubEvery == 0) ids.add(hub)
            hubness.record("question number $i", ids)
        }
    }

    @Test
    fun `nothing is a hub before enough questions have been asked`() {
        val hubness = Hubness()
        ask(hubness, count = 19, hub = "planted")
        assertTrue(hubness.hubs().isEmpty())
    }

    @Test
    fun `a chunk that comes back for most questions is a hub`() {
        val hubness = Hubness()
        ask(hubness, count = 40, hub = "planted")
        assertEquals(setOf("planted"), hubness.hubs())
    }

    @Test
    fun `an item that matches a fair share of the questions is not`() {
        val hubness = Hubness()
        ask(hubness, count = 40, hub = "daily-log", hubEvery = 5) // 20% of the questions
        assertFalse("daily-log" in hubness.hubs())
    }

    @Test
    fun `the same question asked again counts once`() {
        val hubness = Hubness()
        repeat(100) { hubness.record("what is my wifi password", listOf("wifi")) }
        ask(hubness, count = 25)
        assertFalse("one popular question must not make its answer a hub", "wifi" in hubness.hubs())
    }

    @Test
    fun `only the latest questions are remembered`() {
        val hubness = Hubness(window = 30)
        ask(hubness, count = 30, hub = "old-hub")
        assertTrue("old-hub" in hubness.hubs())
        for (i in 1..40) hubness.record("later question $i", listOf("other$i"))
        assertFalse("it has fallen out of the window", "old-hub" in hubness.hubs())
    }

    @Test
    fun `a hub that arrived on its own is moved behind the others`() {
        val hubness = Hubness()
        ask(hubness, count = 40, hub = "planted")
        val result = hubness.demote(listOf(chunk("planted"), chunk("a"), chunk("b"))) { it.id == "planted" }
        assertEquals(listOf("a", "b", "planted"), result.map { it.id })
    }

    @Test
    fun `a hub the person added themselves keeps its place`() {
        val hubness = Hubness()
        ask(hubness, count = 40, hub = "planted")
        val chunks = listOf(chunk("planted"), chunk("a"), chunk("b"))
        assertEquals(chunks, hubness.demote(chunks) { false })
    }

    @Test
    fun `without hubs nothing moves`() {
        val chunks = listOf(chunk("x"), chunk("y"))
        assertEquals(chunks, Hubness().demote(chunks) { true })
    }
}
