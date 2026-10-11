package com.memoryvault.app.ml.rag

import android.content.Context
import androidx.room.Room
import com.memoryvault.app.core.common.util.RelativeDateParser
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.MemoryEntity
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.ml.vector.VectorSearchResult
import com.memoryvault.app.ml.vector.VectorStore
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

/** The real retrieval pipeline over a real database; only vector search is faked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RetrievalPipelineIntegrationTest {

    private lateinit var db: MemoryVaultDatabase
    private val vectors = mockk<VectorStore>()
    private lateinit var pipeline: RetrievalPipeline

    private val now = System.currentTimeMillis()
    private val day = 24L * 60 * 60 * 1000

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, MemoryVaultDatabase::class.java).allowMainThreadQueries().build()
        coEvery { vectors.search(any(), any()) } returns emptyList()
        pipeline = RetrievalPipeline(vectors, db.memoryDao(), db.chunkDao(), PromptBuilder(), RelativeDateParser())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun memory(id: String, filename: String, captured: Long = now, note: String = "") {
        db.memoryDao().insertMemory(
            MemoryEntity(
                id = id, filename = filename, title = filename, uploadDate = captured, modifiedDate = captured,
                mimeType = "text/plain", size = 1, tags = "", userNote = note, ocrText = "", extractedText = "",
                chunkIds = "", localPath = "", status = "READY", type = "TEXT", errorMessage = "",
                sourceUri = "", capturedDate = captured,
            ),
        )
    }

    private suspend fun chunk(id: String, fileId: String, text: String, index: Int = 0) {
        db.chunkDao().insertChunks(listOf(ChunkEntity(id, text, fileId, index, null)))
    }

    private fun denseHit(chunkId: String, fileId: String, text: String = "") =
        VectorSearchResult(chunkId, fileId, text, 0.9f)

    // ---- ordinary questions ----

    @Test
    fun `an empty vault gives an empty context and still a usable prompt`() = runTest {
        val result = pipeline.retrieve("who is Aman")
        assertTrue(result.chunks.isEmpty())
        assertTrue(result.sources.isEmpty())
        assertTrue(result.augmentedPrompt.contains("Question: who is Aman"))
        assertFalse(result.augmentedPrompt.contains("<context>"))
    }

    @Test
    fun `keyword search alone finds the right chunk`() = runTest {
        memory("m1", "policy.txt")
        memory("m2", "hotel.txt")
        chunk("c1", "m1", "Health insurance premium Rs 14,200 due 30 November")
        chunk("c2", "m2", "Hotel Lakeview booking confirmation")
        val result = pipeline.retrieve("when is my insurance premium due")
        assertEquals(listOf("c1"), result.chunks.map { it.id })
        assertEquals(listOf("policy.txt"), result.sources.map { it.filename })
        assertTrue(result.augmentedPrompt.contains("Rs 14,200"))
    }

    @Test
    fun `semantic hits are used when no keyword matches`() = runTest {
        memory("m1", "stay.txt")
        chunk("c1", "m1", "Two nights at the lakeside property")
        coEvery { vectors.search(any(), any()) } returns listOf(denseHit("c1", "m1"))
        val result = pipeline.retrieve("where did I sleep last trip")
        assertEquals(listOf("c1"), result.chunks.map { it.id })
    }

    @Test
    fun `a chunk found both ways ranks above one found one way`() = runTest {
        memory("m1", "a.txt")
        memory("m2", "b.txt")
        chunk("both", "m1", "insurance premium details")
        chunk("dense_only", "m2", "something about cover")
        coEvery { vectors.search(any(), any()) } returns listOf(denseHit("dense_only", "m2"), denseHit("both", "m1"))
        val result = pipeline.retrieve("insurance premium")
        assertEquals("both", result.chunks.first().id)
    }

    @Test
    fun `at most five chunks go into the prompt`() = runTest {
        memory("m1", "a.txt")
        (1..12).forEach { chunk("c$it", "m1", "insurance note number $it", it) }
        val result = pipeline.retrieve("insurance")
        assertEquals(5, result.chunks.size)
    }

    @Test
    fun `identical text is only included once`() = runTest {
        memory("m1", "a.txt")
        memory("m2", "b.txt")
        chunk("c1", "m1", "Aman is my friend from college.")
        chunk("c2", "m2", "Aman is my friend from college.")
        val result = pipeline.retrieve("who is Aman")
        assertEquals(1, result.chunks.size)
    }

    @Test
    fun `the context is capped by size`() = runTest {
        memory("m1", "a.txt")
        (1..4).forEach { chunk("c$it", "m1", "insurance " + "x".repeat(1_900) + it, it) }
        val result = pipeline.retrieve("insurance")
        val total = result.chunks.sumOf { it.text.length }
        assertTrue("context was $total characters", total <= 4_000 + 1_950)
        assertTrue(result.chunks.size in 1..3)
    }

    @Test
    fun `a single very long chunk is still included`() = runTest {
        memory("m1", "a.txt")
        chunk("c1", "m1", "insurance " + "y".repeat(10_000))
        assertEquals(1, pipeline.retrieve("insurance").chunks.size)
    }

    @Test
    fun `a semantic hit whose memory was deleted does not crash or appear as a source`() = runTest {
        coEvery { vectors.search(any(), any()) } returns listOf(denseHit("ghost-chunk", "ghost-file"))
        val result = pipeline.retrieve("anything at all")
        assertTrue(result.sources.isEmpty())
    }

    @Test
    fun `a question made only of filler words falls back to semantic results`() = runTest {
        memory("m1", "a.txt")
        chunk("c1", "m1", "the quick brown fox")
        coEvery { vectors.search(any(), any()) } returns listOf(denseHit("c1", "m1"))
        val result = pipeline.retrieve("what is the")
        assertEquals(listOf("c1"), result.chunks.map { it.id })
    }

    @Test
    fun `user notes appear in the prompt`() = runTest {
        memory("m1", "photo.png", note = "he is my friend Aman")
        chunk("c1", "m1", "photo of a man smiling")
        coEvery { vectors.search(any(), any()) } returns listOf(denseHit("c1", "m1"))
        val prompt = pipeline.retrieve("who is my friend").augmentedPrompt
        assertTrue(prompt.contains("<user_notes>"))
        assertTrue(prompt.contains("he is my friend Aman"))
    }

    @Test
    fun `dates in the retrieved text are labelled relative to today`() = runTest {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        val tomorrow = java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.ENGLISH).format(cal.time)
        memory("m1", "bill.txt")
        chunk("c1", "m1", "Electricity bill. Due date: $tomorrow")
        val prompt = pipeline.retrieve("electricity bill due").augmentedPrompt
        assertTrue(prompt.contains("Due date: $tomorrow (tomorrow)"))
    }

    @Test
    fun `special characters in the question do not break the search`() = runTest {
        memory("m1", "a.txt")
        chunk("c1", "m1", "plain text")
        pipeline.retrieve("'; DROP TABLE chunks; -- % _ \\ \"")
        assertEquals(1, db.chunkDao().getChunkCount())
    }

    @Test
    fun `a very long question is handled`() = runTest {
        memory("m1", "a.txt")
        chunk("c1", "m1", "insurance")
        val result = pipeline.retrieve("insurance " + "filler ".repeat(5_000))
        assertTrue(result.chunks.isNotEmpty())
    }

    // ---- date questions ----

    @Test
    fun `asking about today lists only what was saved today`() = runTest {
        memory("today1", "note.txt", captured = now)
        memory("old", "old.txt", captured = now - 30 * day)
        chunk("t1", "today1", "Aman is my friend")
        chunk("o1", "old", "Aman is also mentioned in this old file")
        val result = pipeline.retrieve("what did I save today about Aman")
        assertEquals(listOf("t1"), result.chunks.map { it.id })
        assertEquals(listOf("note.txt"), result.sources.map { it.filename })
    }

    @Test
    fun `an old item matching the words is left out when a date is given`() = runTest {
        memory("old", "old.txt", captured = now - 40 * day)
        chunk("o1", "old", "electricity bill from long ago")
        memory("new", "new.txt", captured = now)
        chunk("n1", "new", "something unrelated saved today")
        val result = pipeline.retrieve("electricity bill saved today")
        assertEquals(listOf("n1"), result.chunks.map { it.id })
    }

    @Test
    fun `every item from that day shows up even if it does not match the words`() = runTest {
        memory("a", "a.txt", captured = now)
        memory("b", "b.txt", captured = now)
        memory("c", "c.txt", captured = now)
        chunk("ca", "a", "first thing")
        chunk("cb", "b", "second thing")
        chunk("cc", "c", "third thing")
        val result = pipeline.retrieve("what did I upload today")
        assertEquals(setOf("a.txt", "b.txt", "c.txt"), result.sources.map { it.filename }.toSet())
    }

    @Test
    fun `one item with many chunks cannot crowd out the others on that day`() = runTest {
        memory("big", "big.txt", captured = now)
        memory("small", "small.txt", captured = now)
        (1..8).forEach { chunk("big$it", "big", "big document part $it", it) }
        chunk("s1", "small", "tiny note")
        val result = pipeline.retrieve("what did I upload today")
        assertTrue(result.sources.map { it.filename }.containsAll(listOf("big.txt", "small.txt")))
        assertTrue(result.chunks.count { it.fileId == "big" } <= 2)
    }

    @Test
    fun `yesterday finds items saved yesterday`() = runTest {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1); set(Calendar.HOUR_OF_DAY, 12) }
        memory("y", "bill.png", captured = cal.timeInMillis)
        chunk("y1", "y", "Electricity bill Rs 1,284.50")
        val result = pipeline.retrieve("summarise yesterday's uploaded bill")
        assertEquals(listOf("y1"), result.chunks.map { it.id })
    }

    @Test
    fun `a date with nothing saved adds a note for the model`() = runTest {
        memory("m1", "a.txt", captured = now)
        chunk("c1", "m1", "something saved today")
        val result = pipeline.retrieve("anything uploaded 3 days ago")
        assertTrue(result.augmentedPrompt.contains("Nothing was saved on"))
    }

    @Test
    fun `a period with nothing saved says so for the whole period`() = runTest {
        val result = pipeline.retrieve("what did I save last month")
        assertTrue(result.augmentedPrompt.contains("(or that period)"))
    }

    @Test
    fun `no date phrase means no date note`() = runTest {
        memory("m1", "a.txt")
        chunk("c1", "m1", "insurance")
        assertFalse(pipeline.retrieve("insurance").augmentedPrompt.contains("Nothing was saved"))
    }

    @Test
    fun `an explicit day finds items saved on that day`() = runTest {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -3); set(Calendar.HOUR_OF_DAY, 9) }
        memory("d", "doc.txt", captured = cal.timeInMillis)
        chunk("d1", "d", "document from three days ago")
        memory("other", "other.txt", captured = now)
        chunk("o1", "other", "document from today")
        val label = java.text.SimpleDateFormat("d MMM", java.util.Locale.ENGLISH).format(cal.time)
        val result = pipeline.retrieve("documents uploaded on $label")
        assertEquals(listOf("d1"), result.chunks.map { it.id })
    }

    @Test
    fun `the prompt tells the model when each source was saved`() = runTest {
        memory("m1", "bill.txt", captured = now)
        chunk("c1", "m1", "insurance bill")
        val prompt = pipeline.retrieve("insurance").augmentedPrompt
        assertTrue(prompt.contains("(Source: bill.txt, saved "))
    }

    // ---- a date mentioned inside the question, not about when it was saved ----

    @Test
    fun `a date word that is not about saving does not hide older items`() = runTest {
        memory("old", "bill.txt", captured = now - 20 * day)
        chunk("o1", "old", "Electricity bill. Amount due Rs 1,284.50")
        memory("new", "new.txt", captured = now)
        chunk("n1", "new", "unrelated note saved today")
        val result = pipeline.retrieve("is my electricity bill due today")
        assertTrue("o1" in result.chunks.map { it.id })
    }

    @Test
    fun `items from the mentioned day are still surfaced without a save word`() = runTest {
        memory("new", "new.txt", captured = now)
        chunk("n1", "new", "grocery list")
        memory("old", "old.txt", captured = now - 20 * day)
        chunk("o1", "old", "something else entirely")
        val result = pipeline.retrieve("what documents from today")
        assertTrue("n1" in result.chunks.map { it.id })
    }

    @Test
    fun `no nothing saved note appears when the date is just mentioned`() = runTest {
        memory("old", "bill.txt", captured = now - 20 * day)
        chunk("o1", "old", "bill due soon")
        val result = pipeline.retrieve("when is my bill due today")
        assertFalse(result.augmentedPrompt.contains("Nothing was saved"))
    }

    @Test
    fun `a mentioned day boosts its items above equally ranked others`() = runTest {
        memory("a", "a.txt", captured = now - 30 * day)
        memory("b", "b.txt", captured = now)
        chunk("ca", "a", "insurance note")
        chunk("cb", "b", "insurance note two")
        val result = pipeline.retrieve("insurance today")
        assertEquals("cb", result.chunks.first().id)
    }

    @Test
    fun `a day with several items lists all their names for the model`() = runTest {
        memory("a", "note.txt", captured = now)
        memory("b", "water_bill.png", captured = now)
        memory("c", "statement.pdf", captured = now)
        chunk("ca", "a", "first")
        chunk("cb", "b", "second")
        chunk("cc", "c", "third")
        memory("old", "old.txt", captured = now - 10 * day)
        val prompt = pipeline.retrieve("what did I upload today").augmentedPrompt
        assertTrue(prompt.contains("Items saved in the period you asked about:"))
        for (name in listOf("note.txt", "water_bill.png", "statement.pdf")) assertTrue(name, prompt.contains(name))
        assertFalse(prompt.substringAfter("Items saved in the period you asked about:").substringBefore("\n").contains("old.txt"))
    }

    @Test
    fun `an item with no readable text is still named in the day list`() = runTest {
        memory("a", "scan.pdf", captured = now) // no chunks at all
        val prompt = pipeline.retrieve("what did I upload today").augmentedPrompt
        assertTrue(prompt.contains("Items saved in the period you asked about: scan.pdf."))
    }
}
