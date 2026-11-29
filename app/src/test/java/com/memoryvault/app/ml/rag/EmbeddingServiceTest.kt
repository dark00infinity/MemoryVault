package com.memoryvault.app.ml.rag

import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/** Exercises the real EmbeddingService; only the MediaPipe engine underneath is faked. */
class EmbeddingServiceTest {

    private val engine = mockk<TextEmbedderEngine> { every { modelId } returns "model" }
    private val service = EmbeddingService(engine)

    private fun norm(v: FloatArray) = sqrt(v.fold(0.0) { acc, x -> acc + x * x }).toFloat()

    private fun cosine(a: FloatArray, b: FloatArray): Float = a.indices.sumOf { (a[it] * b[it]).toDouble() }.toFloat()

    @Test
    fun `hashEmbed returns the requested dimensions`() {
        assertEquals(100, service.hashEmbed("hello world", 100).size)
        assertEquals(384, service.hashEmbed("hello world", 384).size)
    }

    @Test
    fun `hashEmbed output is unit length`() {
        assertEquals(1f, norm(service.hashEmbed("electricity bill due soon", 100)), 1e-4f)
    }

    @Test
    fun `hashEmbed is deterministic`() {
        assertArrayEquals(service.hashEmbed("same text", 100), service.hashEmbed("same text", 100), 0f)
    }

    @Test
    fun `hashEmbed ignores case`() {
        assertArrayEquals(service.hashEmbed("Hotel Booking", 100), service.hashEmbed("hotel booking", 100), 0f)
    }

    @Test
    fun `hashEmbed gives similar text a higher similarity than unrelated text`() {
        val base = service.hashEmbed("electricity bill for september", 100)
        val similar = service.hashEmbed("electricity bill for october", 100)
        val unrelated = service.hashEmbed("hotel check in third november", 100)
        assertTrue(cosine(base, similar) > cosine(base, unrelated))
    }

    @Test
    fun `hashEmbed copes with text shorter than a trigram`() {
        val empty = service.hashEmbed("", 100)
        val tiny = service.hashEmbed("ab", 100)
        assertEquals(100, empty.size)
        assertTrue(empty.all { it == 0f })
        assertTrue(tiny.all { it == 0f })
    }

    @Test
    fun `hashEmbed has no NaN or infinity for any input`() {
        listOf("", " ", "a", "\u0000\u0000\u0000", "😀😀😀", "x".repeat(100_000)).forEach {
            val v = service.hashEmbed(it, 100)
            assertTrue(v.all { x -> x.isFinite() })
        }
    }

    @Test
    fun `hashEmbed handles non latin text`() {
        val v = service.hashEmbed("बिजली का बिल जमा करना है", 100)
        assertEquals(1f, norm(v), 1e-4f)
    }

    @Test
    fun `embed uses the engine when it returns a vector`() = runTest {
        val expected = FloatArray(100) { it / 100f }
        every { engine.embed("hello") } returns expected
        assertArrayEquals(expected, service.embed("hello"), 0f)
    }

    @Test
    fun `embed falls back to the hash embedding when the engine fails`() = runTest {
        every { engine.embed(any()) } returns null
        val result = service.embed("fallback text")
        assertArrayEquals(service.hashEmbed("fallback text", 100), result, 0f)
    }

    @Test
    fun `embedBatch keeps order and size`() = runTest {
        every { engine.modelId } returns "m"
        every { engine.embed("one") } returns FloatArray(100) { 1f }
        every { engine.embed("two") } returns FloatArray(100) { 2f }
        every { engine.embed("three") } returns null
        val result = service.embedBatch(listOf("one", "two", "three"))
        assertEquals(3, result.size)
        assertEquals(1f, result[0][0], 0f)
        assertEquals(2f, result[1][0], 0f)
        assertArrayEquals(service.hashEmbed("three", 100), result[2], 0f)
    }

    @Test
    fun `embedBatch of nothing is empty and does not touch the engine`() = runTest {
        assertTrue(service.embedBatch(emptyList()).isEmpty())
        verify(exactly = 0) { engine.embed(any()) }
    }

    @Test
    fun `fallback vectors have the same size as the real embedder`() = runTest {
        every { engine.embed(any()) } returns null
        // The vector store mixes both kinds, so their dimensions must agree (the bundled model is 100-d).
        assertEquals(100, service.embed("x").size)
    }

    @Test
    fun `vectors from the real model carry its name and stand-ins carry a name of their own`() = runTest {
        every { engine.modelId } returns "real-model-v1"
        every { engine.embed("works") } returns FloatArray(8) { 1f }
        every { engine.embed("fails") } returns null
        val (good, stand) = service.embedLabelled(listOf("works", "fails"))
        assertEquals("real-model-v1", good.modelId)
        assertEquals(EmbeddingService.FALLBACK_MODEL_ID, stand.modelId)
        assertTrue("the stand-in must never pass for the real model", stand.modelId != "real-model-v1")
    }

    @Test
    fun `different texts give different fallback vectors`() {
        val a = service.hashEmbed("alpha beta gamma", 100)
        val b = service.hashEmbed("completely different words", 100)
        assertTrue(a.indices.any { abs(a[it] - b[it]) > 1e-6f })
    }

    @Test
    fun `a question embedded twice costs one engine call`() = runTest {
        val vector = FloatArray(4) { it + 1f }
        every { engine.embed("when is my bill due", com.memoryvault.app.ml.embedding.EmbedRole.QUERY) } returns vector
        val first = service.embedQuery("when is my bill due")
        val second = service.embedQuery("when is my bill due")
        assertArrayEquals(first, second, 0f)
        verify(exactly = 1) { engine.embed("when is my bill due", com.memoryvault.app.ml.embedding.EmbedRole.QUERY) }
    }

    @Test
    fun `changing the returned vector does not change the remembered one`() = runTest {
        every { engine.embed("q", com.memoryvault.app.ml.embedding.EmbedRole.QUERY) } returns floatArrayOf(1f, 2f)
        service.embedQuery("q")[0] = 99f
        assertEquals(1f, service.embedQuery("q")[0], 0f)
    }

    @Test
    fun `a failed embedding is not remembered`() = runTest {
        every { engine.embed("q", com.memoryvault.app.ml.embedding.EmbedRole.QUERY) } returnsMany listOf(null, floatArrayOf(5f, 6f))
        assertEquals(0, service.embedQuery("q").size) // no stand-in vector while the engine is unavailable
        assertEquals(2, service.embedQuery("q").size) // asked again, the working engine answers
    }

    @Test
    fun `after a change of model the same question is embedded again`() = runTest {
        val role = com.memoryvault.app.ml.embedding.EmbedRole.QUERY
        every { engine.embed("q", role) } returnsMany listOf(floatArrayOf(1f), floatArrayOf(2f, 3f))
        service.embedQuery("q")
        every { engine.modelId } returns "newer model"
        assertEquals(2, service.embedQuery("q").size)
    }

    @Test
    fun `only the most recent questions are remembered`() = runTest {
        every { engine.embed(any(), com.memoryvault.app.ml.embedding.EmbedRole.QUERY) } returns floatArrayOf(1f)
        repeat(40) { service.embedQuery("question $it") }
        service.embedQuery("question 0") // pushed out by now
        verify(exactly = 2) { engine.embed("question 0", com.memoryvault.app.ml.embedding.EmbedRole.QUERY) }
    }
}
