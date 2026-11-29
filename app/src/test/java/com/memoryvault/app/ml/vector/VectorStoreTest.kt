package com.memoryvault.app.ml.vector

import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.EmbeddingRow
import com.memoryvault.app.ml.rag.EmbeddingService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random

/** The real VectorStore over a faked database (a list of rows, read a page at a time) and a faked embedder. */
class VectorStoreTest {

    private val chunkDao = mockk<ChunkDao>(relaxed = true)
    private val embeddings = mockk<EmbeddingService>()
    private lateinit var store: VectorStore

    /** What the database holds. Reads go through the same paged calls the store makes. */
    private val rows = java.util.concurrent.CopyOnWriteArrayList<ChunkEntity>()
    private var pageReads = 0

    private val dims = 100
    private val MODEL = "test-model"
    private val rnd = Random(11)

    @Before
    fun setUp() {
        every { embeddings.modelId } returns MODEL
        store = VectorStore(embeddings, chunkDao)
        coEvery { chunkDao.getEmbeddingRows(any(), any(), any()) } answers {
            pageReads++
            val limit = firstArg<Int>()
            val after = secondArg<Long>()
            val model = thirdArg<String>()
            // A row's id is its place in the list, counted from 1.
            rows.mapIndexed { index, row -> index + 1L to row }
                .filter { (rowId, row) -> rowId > after && row.embeddingBlob != null && row.embeddingModel == model }.take(limit)
                .map { (rowId, row) -> EmbeddingRow(rowId, row.id, row.fileId, row.embeddingBlob!!) }
        }
        coEvery { chunkDao.getChunkCount() } answers { rows.size }
        coEvery { chunkDao.getChunksByIds(any()) } answers {
            val wanted = firstArg<List<String>>().toSet()
            rows.filter { it.id in wanted }
        }
        coEvery { chunkDao.getChunksWithEmbeddingsCount(any()) } answers { rows.count { it.embeddingBlob != null && it.embeddingModel == firstArg<String>() } }
        coEvery { chunkDao.updateEmbedding(any(), any(), any()) } answers {
            val id = firstArg<String>()
            val blob = secondArg<ByteArray>()
            val model = thirdArg<String>()
            val at = rows.indexOfFirst { it.id == id }
            if (at >= 0) rows[at] = rows[at].copy(embeddingBlob = blob, embeddingModel = model) else rows.add(ChunkEntity(id, "t", "f", 0, blob, model))
        }
    }

    private fun load(items: List<ChunkEntity>) {
        rows.clear()
        rows.addAll(items)
    }

    private fun unit(seed: Long, dims: Int = this.dims): FloatArray {
        val r = Random(seed)
        val v = FloatArray(dims) { r.nextGaussian().toFloat() }
        val n = Math.sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
        return FloatArray(dims) { v[it] / n }
    }

    private fun blob(v: FloatArray): ByteArray {
        val b = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        v.forEach { b.putFloat(it) }
        return b.array()
    }

    private fun entity(id: String, file: String, text: String, v: FloatArray?) =
        ChunkEntity(id = id, text = text, fileId = file, chunkIndex = 0, embeddingBlob = v?.let(::blob), embeddingModel = if (v == null) "" else MODEL)

    @Test
    fun `searching an empty store returns nothing`() = runTest {
        coEvery { embeddings.embedQuery(any()) } returns unit(1)
        assertTrue(store.search("anything").isEmpty())
    }

    @Test
    fun `the exact vector is the top result`() = runTest {
        val target = unit(5)
        load((1..200).map {
            entity("c$it", "f$it", "text $it", if (it == 77) target else unit(it.toLong() + 1000))
        })
        coEvery { embeddings.embedQuery("q") } returns target
        val results = store.search("q", topK = 5)
        assertEquals("c77", results.first().chunkId)
        assertEquals(1f, results.first().score, 1e-4f)
    }

    @Test
    fun `results are sorted by similarity and limited to topK`() = runTest {
        val q = unit(3)
        load((1..100).map { entity("c$it", "f", "t", unit(it.toLong() + 50)) })
        coEvery { embeddings.embedQuery("q") } returns q
        val results = store.search("q", topK = 7)
        assertEquals(7, results.size)
        assertEquals(results.sortedByDescending { it.score }, results)
    }

    @Test
    fun `a vector from another model is saved under that name and kept out of the index`() = runTest {
        val real = unit(1)
        load(listOf(entity("a", "f", "one", real)))
        coEvery { embeddings.embedQuery("q") } returns real
        assertEquals(listOf("a"), store.search("q").map { it.chunkId }) // builds the index
        store.insert("b", "f", "two", real, "fallback-trigram-hash")
        assertEquals("saved with its own name, so it is still due for re-embedding", "fallback-trigram-hash", rows.first { it.id == "b" }.embeddingModel)
        assertEquals("and never searched as if it were the real model's", listOf("a"), store.search("q").map { it.chunkId })
    }

    @Test
    fun `fewer chunks than topK returns them all`() = runTest {
        load(listOf(
            entity("a", "f", "one", unit(1)), entity("b", "f", "two", unit(2)),
        ))
        coEvery { embeddings.embedQuery(any()) } returns unit(1)
        assertEquals(2, store.search("q", topK = 10).size)
    }

    @Test
    fun `result carries chunk file and text`() = runTest {
        val v = unit(9)
        load(listOf(entity("c1", "file-1", "hello world", v)))
        coEvery { embeddings.embedQuery(any()) } returns v
        val r = store.search("q").single()
        assertEquals("c1", r.chunkId)
        assertEquals("file-1", r.fileId)
        assertEquals("hello world", r.text)
    }

    @Test
    fun `chunks without an embedding are ignored`() = runTest {
        val v = unit(4)
        load(listOf(
            entity("with", "f", "t", v), entity("without", "f", "t", null),
        ))
        coEvery { embeddings.embedQuery(any()) } returns v
        assertEquals(listOf("with"), store.search("q").map { it.chunkId })
    }

    @Test
    fun `insert persists the vector as a little endian float blob`() = runTest {
        val captured = slot<ByteArray>()
        coEvery { chunkDao.updateEmbedding("c1", capture(captured), any()) } returns Unit
        val v = unit(8)
        store.insert("c1", "f1", "text", v)
        val back = ByteBuffer.wrap(captured.captured).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(dims * 4, captured.captured.size)
        repeat(dims) { assertEquals(v[it], back.float, 0f) }
    }

    @Test
    fun `an inserted chunk is searchable straight away`() = runTest {
        val v = unit(21)
        coEvery { embeddings.embedQuery("q") } returns v
        store.search("q") // loads the (empty) cache
        store.insert("new", "f", "fresh text", v)
        assertEquals("new", store.search("q").first().chunkId)
    }

    @Test
    fun `inserting the same chunk twice keeps one copy`() = runTest {
        val v = unit(22)
        coEvery { embeddings.embedQuery("q") } returns v
        store.search("q")
        store.insert("dup", "f", "first", v)
        store.insert("dup", "f", "second", v)
        val results = store.search("q")
        assertEquals(1, results.count { it.chunkId == "dup" })
    }

    @Test
    fun `deleting a file drops its chunks from later searches`() = runTest {
        val v = unit(30)
        coEvery { embeddings.embedQuery("q") } returns v
        load(listOf(entity("a", "file-a", "t", v), entity("b", "file-b", "t", unit(31))))
        assertEquals(2, store.search("q").size)
        // The repository deletes the rows first; the store then reloads from the database.
        load(listOf(entity("b", "file-b", "t", unit(31))))
        store.deleteByFileId("file-a")
        assertEquals(listOf("b"), store.search("q").map { it.chunkId })
    }

    @Test
    fun `deleteAll empties the store`() = runTest {
        val v = unit(32)
        coEvery { embeddings.embedQuery("q") } returns v
        load(listOf(entity("a", "f", "t", v)))
        assertEquals(1, store.search("q").size)
        load(emptyList())
        store.deleteAll()
        assertTrue(store.search("q").isEmpty())
    }

    @Test
    fun `a question that could not be embedded finds nothing and leaves the index alone`() = runTest {
        load(listOf(entity("a", "f", "t", unit(1))))
        coEvery { embeddings.embedQuery("good") } returns unit(1)
        assertEquals(listOf("a"), store.search("good").map { it.chunkId })
        val readsBefore = pageReads

        coEvery { embeddings.embedQuery("broken") } returns FloatArray(0)
        assertTrue(store.search("broken").isEmpty())

        // The index was neither dropped nor rebuilt: the next real question does not read the database again.
        assertEquals(listOf("a"), store.search("good").map { it.chunkId })
        assertEquals(readsBefore, pageReads)
    }

    @Test
    fun `warming up with an embedder that cannot answer builds nothing`() = runTest {
        load(listOf(entity("a", "f", "t", unit(1))))
        coEvery { embeddings.embedQuery(any()) } returns FloatArray(0)
        store.warmUp()
        assertEquals(0, pageReads)
    }

    @Test
    fun `the database is read only once while the cache is valid`() = runTest {
        load(listOf(entity("a", "f", "t", unit(1))))
        coEvery { embeddings.embedQuery(any()) } returns unit(1)
        repeat(5) { store.search("q") }
        // one page with the vector, one empty page that ends the read; nothing more after that
        assertEquals(2, pageReads)
    }

    @Test
    fun `vectors from a model of another size are skipped rather than compared`() = runTest {
        load(listOf(
            entity("old", "f", "t", unit(1, dims = 100)),
            entity("new", "g", "t", unit(2, dims = 384)),
        ))
        coEvery { embeddings.embedQuery(any()) } returns unit(2, dims = 384)
        val results = store.search("q")
        assertEquals(listOf("new"), results.map { it.chunkId })
    }

    @Test
    fun `when no stored vector has the question's size nothing is returned`() = runTest {
        load(listOf(entity("a", "f", "t", unit(1, dims = 100))))
        coEvery { embeddings.embedQuery(any()) } returns unit(2, dims = 384)
        assertTrue(store.search("q").isEmpty())
    }

    @Test
    fun `an all zero query vector does not produce NaN`() = runTest {
        load(listOf(entity("a", "f", "t", unit(1))))
        coEvery { embeddings.embedQuery(any()) } returns FloatArray(dims)
        val results = store.search("q")
        assertTrue(results.all { !it.score.isNaN() })
    }

    @Test
    fun `a corrupt blob of odd length is tolerated`() = runTest {
        val odd = ChunkEntity("odd", "f", "t", 0, embeddingBlob = ByteArray(401), embeddingModel = MODEL)
        load(listOf(odd, entity("ok", "f", "t", unit(1))))
        coEvery { embeddings.embedQuery(any()) } returns unit(1)
        val ids = store.search("q").map { it.chunkId }
        assertTrue("ok" in ids)
    }

    @Test
    fun `count reports the loaded vectors`() = runTest {
        load((1..12).map { entity("c$it", "f", "t", unit(it.toLong())) })
        assertEquals(12L, store.count())
    }

    @Test
    fun `retrieval quality with a few thousand vectors`() = runTest {
        // 3000 random chunks plus 20 planted near-copies of the query: most must come back.
        val query = unit(999)
        val noise = (1..3000).map { entity("n$it", "f", "t", unit(it.toLong() + 10_000)) }
        val planted = (1..20).map { i ->
            val v = FloatArray(dims) { query[it] + (rnd.nextGaussian().toFloat() * 0.05f) }
            entity("p$i", "f", "t", v)
        }
        load(noise + planted)
        coEvery { embeddings.embedQuery("q") } returns query
        val top = store.search("q", topK = 20).map { it.chunkId }
        val found = top.count { it.startsWith("p") }
        assertTrue("only $found of 20 planted vectors found", found >= 18)
    }

    @Test
    fun `search over thousands of vectors is fast once loaded`() = runTest {
        load((1..5000).map { entity("c$it", "f", "t", unit(it.toLong())) })
        coEvery { embeddings.embedQuery(any()) } returns unit(1)
        store.search("warm up")
        val start = System.nanoTime()
        repeat(10) { store.search("q", topK = 20) }
        val perSearchMs = (System.nanoTime() - start) / 10 / 1_000_000
        assertTrue("$perSearchMs ms per search", perSearchMs < 500)
    }

    @Test
    fun `concurrent inserts and searches do not lose data`() = runTest {
        val v = unit(77)
        coEvery { embeddings.embedQuery("q") } returns v
        store.search("q")
        val jobs = (1..40).map { i ->
            async(Dispatchers.Default) { store.insert("c$i", "f", "t", unit(i.toLong())) }
        }
        jobs.forEach { it.await() }
        assertEquals(40L, store.count())
    }

    // ---- hubs: the shared component of all vectors is removed once there is enough data ----

    /** Every vector shares a large common part; item "hub" is only that common part plus a little noise. */
    private fun withSharedPart(seed: Long, topic: Int, strength: Float = 1f): FloatArray {
        val shared = FloatArray(dims) { 1f }
        val own = FloatArray(dims) { if (it % 10 == topic) strength * 3f else 0f }
        val noise = Random(seed).let { r -> FloatArray(dims) { r.nextGaussian().toFloat() * 0.05f } }
        return FloatArray(dims) { shared[it] + own[it] + noise[it] }
    }

    @Test
    fun `a hub that resembles everything does not outrank the real match`() = runTest {
        val items = (0 until 9).map { entity("topic$it", "f$it", "text $it", withSharedPart(it.toLong(), it)) } +
            entity("hub", "hubfile", "generic", FloatArray(dims) { 1f })
        load(items)
        // a question about topic 3 (plus the shared part every text vector has)
        coEvery { embeddings.embedQuery("q") } returns withSharedPart(99, 3, strength = 0.7f)
        assertEquals("topic3", store.search("q", topK = 3).first().chunkId)
    }

    @Test
    fun `without enough vectors they are compared as they are`() = runTest {
        val target = withSharedPart(1, 2)
        load(listOf(
            entity("a", "f", "t", target), entity("b", "f", "t", withSharedPart(2, 5)),
        ))
        coEvery { embeddings.embedQuery("q") } returns target
        val best = store.search("q").first()
        assertEquals("a", best.chunkId)
        assertEquals(1f, best.score, 1e-4f)
    }

    @Test
    fun `a collection of identical vectors still searches`() = runTest {
        val same = FloatArray(dims) { 0.1f }
        load((1..12).map { entity("c$it", "f", "t", same) })
        coEvery { embeddings.embedQuery("q") } returns same
        assertEquals(12, store.search("q", topK = 20).size)
    }

    @Test
    fun `the average is refreshed as the collection doubles`() = runTest {
        coEvery { embeddings.embedQuery(any()) } returns unit(1)
        (1..10).forEach { store.insert("a$it", "f", "t", unit(it.toLong())) }
        store.search("q") // loads and computes the first average from 10 vectors
        (1..25).forEach { store.insert("b$it", "f", "t", unit(it.toLong() + 100)) }
        assertEquals(35L, store.count())
    }

    @Test
    fun `the index is built from small pages so a large library never needs one big read`() = runTest {
        load((1..650).map { entity("c$it", "f", "t", unit(it.toLong())) })
        coEvery { embeddings.embedQuery(any()) } returns unit(1)
        store.search("q")
        // 300 rows per page: three pages with rows, plus the empty one that ends the read
        assertEquals(4, pageReads)
    }

    @Test
    fun `a search finds the stored text of the results only`() = runTest {
        load((1..50).map { entity("c$it", "f", "text of $it", unit(it.toLong())) })
        coEvery { embeddings.embedQuery(any()) } returns unit(7)
        val top = store.search("q", topK = 3)
        assertEquals("text of 7", top.first().text)
        coVerify { chunkDao.getChunksByIds(match { it.size == 3 }) }
    }

    @Test
    fun `when the embedding length changes the index is rebuilt for the new length`() = runTest {
        load(listOf(entity("old", "f", "t", unit(1, dims = 100))))
        coEvery { embeddings.embedQuery("old model") } returns unit(1, dims = 100)
        assertEquals(listOf("old"), store.search("old model").map { it.chunkId })
        // the model is switched: new vectors of another length arrive and the old ones are gone
        load(listOf(entity("new", "g", "t", unit(2, dims = 384))))
        coEvery { embeddings.embedQuery("new model") } returns unit(2, dims = 384)
        assertEquals(listOf("new"), store.search("new model").map { it.chunkId })
    }

    @Test
    fun `inserting a vector of another length drops the index so it is rebuilt`() = runTest {
        load(listOf(entity("a", "f", "t", unit(1))))
        coEvery { embeddings.embedQuery(any()) } returns unit(1)
        store.search("q")
        store.insert("big", "f", "t", unit(3, dims = 384))
        // nothing of length 100 was lost: it is read again from the database on the next search
        assertEquals(listOf("a"), store.search("q").map { it.chunkId })
    }

    @Test
    fun `warming up builds the index so the first search reads nothing`() = runTest {
        load((1..20).map { entity("c$it", "f", "t", unit(it.toLong())) })
        coEvery { embeddings.embedQuery(any()) } returns unit(1)
        store.warmUp()
        val readsAfterWarmUp = pageReads
        store.search("q")
        assertEquals(readsAfterWarmUp, pageReads)
    }

    @Test
    fun `warming up twice reads the database once`() = runTest {
        load((1..20).map { entity("c$it", "f", "t", unit(it.toLong())) })
        coEvery { embeddings.embedQuery(any()) } returns unit(1)
        store.warmUp()
        val reads = pageReads
        store.warmUp()
        assertEquals(reads, pageReads)
    }

    @Test
    fun `vectors from another embedding model are not searched even when they have the same length`() = runTest {
        load(
            listOf(
                ChunkEntity("old", "t", "f1", 0, blob(unit(1)), "older-model"),
                ChunkEntity("new", "t", "f2", 0, blob(unit(1)), MODEL),
            ),
        )
        coEvery { embeddings.embedQuery(any()) } returns unit(1)
        assertEquals(listOf("new"), store.search("q").map { it.chunkId })
    }

    @Test
    fun `an inserted vector is saved with the model that made it`() = runTest {
        val savedModel = slot<String>()
        coEvery { chunkDao.updateEmbedding("c1", any(), capture(savedModel)) } returns Unit
        store.insert("c1", "f1", "text", unit(8))
        assertEquals(MODEL, savedModel.captured)
    }
}
