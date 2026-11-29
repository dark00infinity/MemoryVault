package com.memoryvault.app.core.data

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.memoryvault.app.core.data.repository.MemoryRepositoryImpl
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.FtsQuery
import com.memoryvault.app.core.data.room.MemoryEntity
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.di.DatabaseModule
import com.memoryvault.app.ml.vector.VectorSearchResult
import com.memoryvault.app.ml.vector.VectorStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Real Room (SQLite under Robolectric) with the app's schema, DAOs and repository. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseIntegrationTest {

    private lateinit var db: MemoryVaultDatabase
    private val vectorStore = mockk<VectorStore>(relaxed = true)
    private val fileStorage = mockk<FileStorageRepository>(relaxed = true)
    private lateinit var repo: MemoryRepositoryImpl

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, MemoryVaultDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(object : RoomDatabase.Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(DatabaseModule.SOURCE_URI_TRIGGER_SQL)
                }
            })
            .build()
        coEvery { vectorStore.search(any(), any()) } returns emptyList()
        repo = MemoryRepositoryImpl(db, db.memoryDao(), db.chunkDao(), vectorStore, fileStorage)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private var counter = 0

    private fun memory(
        filename: String,
        captured: Long = 1_000L,
        note: String = "",
        text: String = "",
        sourceUri: String = "",
        id: String = "m${counter++}",
    ) = MemoryEntity(
        id = id, filename = filename, title = filename.substringBeforeLast('.'),
        uploadDate = captured, modifiedDate = captured, mimeType = "text/plain", size = 1,
        tags = "", userNote = note, ocrText = "", extractedText = text, chunkIds = "",
        localPath = "/tmp/$id", status = "READY", type = "TEXT", errorMessage = "",
        sourceUri = sourceUri, capturedDate = captured,
    )

    private fun chunk(id: String, fileId: String, text: String, blob: ByteArray? = null) =
        ChunkEntity(id = id, text = text, fileId = fileId, chunkIndex = 0, embeddingBlob = blob)

    // ---- date range query ----

    @Test
    fun `date range includes the start and excludes the end`() = runTest {
        val dao = db.memoryDao()
        dao.insertMemory(memory("before.txt", captured = 999))
        dao.insertMemory(memory("start.txt", captured = 1_000))
        dao.insertMemory(memory("inside.txt", captured = 1_500))
        dao.insertMemory(memory("last.txt", captured = 1_999))
        dao.insertMemory(memory("end.txt", captured = 2_000))
        val names = dao.getMemoriesCapturedBetween(1_000, 2_000, 50).map { it.filename }
        assertEquals(listOf("last.txt", "inside.txt", "start.txt"), names)
    }

    @Test
    fun `date range honours the limit and returns newest first`() = runTest {
        val dao = db.memoryDao()
        (1..30).forEach { dao.insertMemory(memory("f$it.txt", captured = 1_000L + it)) }
        val result = dao.getMemoriesCapturedBetween(0, 10_000, 10)
        assertEquals(10, result.size)
        assertEquals("f30.txt", result.first().filename)
    }

    @Test
    fun `an empty date range returns nothing`() = runTest {
        db.memoryDao().insertMemory(memory("a.txt", captured = 5_000))
        assertTrue(db.memoryDao().getMemoriesCapturedBetween(10, 20, 10).isEmpty())
        assertTrue(db.memoryDao().getMemoriesCapturedBetween(5_000, 5_000, 10).isEmpty())
    }

    // ---- unique source uri ----

    @Test
    fun `the same source uri cannot be stored twice`() = runTest {
        val dao = db.memoryDao()
        dao.insertMemory(memory("a.png", sourceUri = "content://x/1", id = "first"))
        dao.insertMemory(memory("a.png", sourceUri = "content://x/1", id = "second"))
        assertEquals(1, dao.getAllMemories().first().size)
        assertNotNull(dao.getMemoryBySourceUri("content://x/1"))
    }

    @Test
    fun `memories without a source uri may repeat`() = runTest {
        val dao = db.memoryDao()
        repeat(3) { dao.insertMemory(memory("manual.txt", sourceUri = "")) }
        assertEquals(3, dao.getAllMemories().first().size)
    }

    @Test
    fun `an unknown source uri finds nothing`() = runTest {
        assertNull(db.memoryDao().getMemoryBySourceUri("content://nothing"))
    }

    // ---- chunks ----

    @Test
    fun `chunks round trip and delete by file`() = runTest {
        val dao = db.chunkDao()
        dao.insertChunks(listOf(chunk("c1", "f1", "one"), chunk("c2", "f1", "two"), chunk("c3", "f2", "three")))
        assertEquals(2, dao.getChunksForFile("f1").size)
        dao.deleteChunksForFile("f1")
        assertTrue(dao.getChunksForFile("f1").isEmpty())
        assertEquals(1, dao.getChunkCount())
    }

    @Test
    fun `getChunksByIds copes with an empty list and unknown ids`() = runTest {
        val dao = db.chunkDao()
        dao.insertChunks(listOf(chunk("c1", "f1", "one")))
        assertTrue(dao.getChunksByIds(emptyList()).isEmpty())
        assertEquals(listOf("c1"), dao.getChunksByIds(listOf("c1", "ghost")).map { it.id })
    }

    @Test
    fun `inserting a chunk id twice replaces it`() = runTest {
        val dao = db.chunkDao()
        dao.insertChunks(listOf(chunk("c1", "f1", "old")))
        dao.insertChunks(listOf(chunk("c1", "f1", "new")))
        assertEquals("new", dao.getChunksByIds(listOf("c1")).single().text)
    }

    @Test
    fun `embedding bookkeeping`() = runTest {
        val dao = db.chunkDao()
        dao.insertChunks(listOf(chunk("c1", "f", "a"), chunk("c2", "f", "b", ByteArray(8))))
        assertEquals(2, dao.countNeedingEmbedding("m")) // c1 has no vector, c2's vector is from no known model
        dao.updateEmbedding("c1", ByteArray(8), "m")
        assertEquals(1, dao.countNeedingEmbedding("m"))
        dao.updateEmbedding("c2", ByteArray(8), "m")
        assertEquals(0, dao.countNeedingEmbedding("m"))
        assertEquals(2, dao.getChunksWithEmbeddings().size)
    }

    @Test
    fun `chunk text search is case insensitive and matches whole words and word beginnings`() = runTest {
        val dao = db.chunkDao()
        dao.insertChunks(listOf(chunk("c1", "f", "Health INSURANCE policy"), chunk("c2", "f", "hotel booking"), chunk("c3", "f", "my parents")))
        assertEquals(listOf("c1"), dao.findMatching(FtsQuery.term("insurance")!!, 50).map { it.id })
        assertEquals(listOf("c1"), dao.findMatching(FtsQuery.term("insur")!!, 50).map { it.id })
        assertEquals(listOf("c1"), dao.findMatching(FtsQuery.phrase("insurance pol")!!, 50).map { it.id })
        assertEquals(1, dao.countMatching(FtsQuery.term("hotel")!!))
        // Not inside a word: "rent" used to match "parents".
        assertTrue(dao.findMatching(FtsQuery.term("rent")!!, 50).isEmpty())
        assertTrue(dao.findMatching(FtsQuery.term("surance")!!, 50).isEmpty())
    }

    @Test
    fun `the full-text index follows inserts, updates and deletes`() = runTest {
        val dao = db.chunkDao()
        dao.insertChunks(listOf(chunk("c1", "gone", "passport renewal"), chunk("c2", "kept", "passport copy")))
        assertEquals(2, dao.countMatching(FtsQuery.term("passport")!!))
        dao.deleteChunksForFile("gone")
        assertEquals(listOf("c2"), dao.findMatching(FtsQuery.term("passport")!!, 50).map { it.id })
        // A vector being saved rewrites the row; the text must still be found exactly once.
        dao.updateEmbedding("c2", ByteArray(8), "m")
        assertEquals(1, dao.countMatching(FtsQuery.term("passport")!!))
        db.memoryDao().insertMemory(memory("doctor_appointment.txt", id = "d", note = "Dr Rao"))
        assertEquals(listOf("d"), db.memoryDao().searchLabels(FtsQuery.term("doctor")!!))
        assertEquals(listOf("d"), db.memoryDao().searchLabels(FtsQuery.term("rao")!!))
    }

    @Test
    fun `a blob of a few kilobytes is stored intact`() = runTest {
        val dao = db.chunkDao()
        val blob = ByteArray(400) { it.toByte() }
        dao.insertChunks(listOf(chunk("c1", "f", "a", blob)))
        assertTrue(blob.contentEquals(dao.getChunksWithEmbeddings().single().embeddingBlob))
    }

    // ---- keyword search in the repository ----

    @Test
    fun `a blank query finds nothing`() = runTest {
        db.memoryDao().insertMemory(memory("a.txt", text = "anything"))
        assertTrue(repo.searchMemories("").isEmpty())
        assertTrue(repo.searchMemories("   ").isEmpty())
    }

    @Test
    fun `multi word queries find memories containing any of the words best match first`() = runTest {
        val dao = db.memoryDao()
        dao.insertMemory(memory("one.txt", text = "electricity bill September", captured = 1))
        dao.insertMemory(memory("two.txt", text = "hotel booking", captured = 2))
        dao.insertMemory(memory("three.txt", text = "electricity only", captured = 3))
        val names = repo.searchMemories("electricity bill").map { it.memoryItem.filename }
        assertEquals("one.txt", names.first())
        assertTrue("three.txt" in names)
        assertFalse("two.txt" in names)
    }

    @Test
    fun `a whole question is searched by its content words`() = runTest {
        db.memoryDao().insertMemory(memory("policy.txt", text = "Health insurance premium Rs 14,200 due 30 November"))
        val names = repo.searchMemories("when is my insurance premium due").map { it.memoryItem.filename }
        assertEquals(listOf("policy.txt"), names)
    }

    @Test
    fun `search matches the file name note and text`() = runTest {
        val dao = db.memoryDao()
        dao.insertMemory(memory("passport_scan.txt"))
        dao.insertMemory(memory("a.txt", note = "wedding trip"))
        assertEquals(listOf("passport_scan.txt"), repo.searchMemories("passport").map { it.memoryItem.filename })
        assertEquals(listOf("a.txt"), repo.searchMemories("wedding").map { it.memoryItem.filename })
    }

    @Test
    fun `sql injection text is treated as plain text`() = runTest {
        db.memoryDao().insertMemory(memory("keep.txt", text = "important"))
        val results = repo.searchMemories("'; DROP TABLE memories; --")
        assertTrue(results.isEmpty())
        assertEquals(1, db.memoryDao().getAllMemories().first().size)
    }

    @Test
    fun `like wildcards in the query do not match everything`() = runTest {
        val dao = db.memoryDao()
        dao.insertMemory(memory("a.txt", text = "plain words"))
        dao.insertMemory(memory("b.txt", text = "50% discount"))
        val names = repo.searchMemories("50%").map { it.memoryItem.filename }
        assertTrue("b.txt" in names)
        assertFalse("a.txt" in names)
    }

    @Test
    fun `semantic hits are added after keyword hits without duplicates`() = runTest {
        val dao = db.memoryDao()
        dao.insertMemory(memory("kw.txt", text = "hotel lakeview", id = "kw"))
        dao.insertMemory(memory("sem.txt", text = "accommodation details", id = "sem"))
        coEvery { vectorStore.search(any(), any()) } returns listOf(
            VectorSearchResult("c1", "kw", "hotel lakeview", 0.9f),
            VectorSearchResult("c2", "sem", "accommodation details", 0.8f),
            VectorSearchResult("c3", "sem", "more", 0.7f),
        )
        val names = repo.searchMemories("hotel").map { it.memoryItem.filename }
        assertEquals(listOf("kw.txt", "sem.txt"), names)
    }

    @Test
    fun `a semantic hit for a deleted memory is skipped`() = runTest {
        coEvery { vectorStore.search(any(), any()) } returns listOf(VectorSearchResult("c", "ghost", "t", 0.9f))
        assertTrue(repo.searchMemories("anything here").isEmpty())
    }

    // ---- deleting ----

    @Test
    fun `deleting a memory removes its chunks its row and its file`() = runTest {
        db.memoryDao().insertMemory(memory("a.txt", id = "gone"))
        db.chunkDao().insertChunks(listOf(chunk("c1", "gone", "x"), chunk("c2", "other", "y")))
        repo.deleteMemory("gone")
        assertNull(db.memoryDao().getMemoryById("gone"))
        assertTrue(db.chunkDao().getChunksForFile("gone").isEmpty())
        assertEquals(1, db.chunkDao().getChunkCount())
        coVerify { vectorStore.deleteByFileId("gone") }
        coVerify { fileStorage.deleteFile("/tmp/gone") }
    }

    @Test
    fun `deleting an unknown memory is harmless`() = runTest {
        repo.deleteMemory("never-existed")
        assertEquals(0, db.memoryDao().getAllMemories().first().size)
    }

    @Test
    fun `deleting everything clears memories chunks and files`() = runTest {
        db.memoryDao().insertMemory(memory("a.txt", id = "a"))
        db.memoryDao().insertMemory(memory("b.txt", id = "b"))
        db.chunkDao().insertChunks(listOf(chunk("c1", "a", "x")))
        repo.deleteAllMemories()
        assertEquals(0, db.memoryDao().getAllMemories().first().size)
        assertEquals(0, db.chunkDao().getChunkCount())
        coVerify { fileStorage.deleteFile("/tmp/a") }
        coVerify { fileStorage.deleteFile("/tmp/b") }
        coVerify { vectorStore.deleteAll() }
    }

    @Test
    fun `memory fields survive a round trip through the database`() = runTest {
        val item = com.memoryvault.app.core.domain.model.MemoryItem(
            id = "rt", filename = "bill.png", title = "bill", mimeType = "image/png", size = 42,
            tags = listOf("home", "utilities"), userNote = "pay soon", capturedDate = 12_345,
            status = com.memoryvault.app.core.domain.model.MemoryStatus.READY,
            type = com.memoryvault.app.core.domain.model.MemoryType.IMAGE,
            sourceUri = "content://x/9",
        )
        repo.insertMemory(item)
        val back = repo.getMemoryById("rt")!!
        assertEquals(listOf("home", "utilities"), back.tags)
        assertEquals("pay soon", back.userNote)
        assertEquals(12_345L, back.capturedDate)
        assertEquals(com.memoryvault.app.core.domain.model.MemoryType.IMAGE, back.type)
        assertEquals("content://x/9", back.sourceUri)
    }

    @Test
    fun `unicode text is stored and searched`() = runTest {
        db.memoryDao().insertMemory(memory("hindi.txt", text = "बिजली का बिल जमा करना है"))
        assertEquals(listOf("hindi.txt"), repo.searchMemories("बिजली").map { it.memoryItem.filename })
    }

    @Test
    fun `a word found in very many items gives only the newest hundred of them`() = runTest {
        (1..130).forEach { db.memoryDao().insertMemory(memory("n$it.txt", text = "receipt", captured = it.toLong(), id = "n$it")) }
        // Enough items without the word that it still counts as telling them apart.
        (1..1_000).forEach { db.memoryDao().insertMemory(memory("other$it.txt", text = "letter", id = "o$it")) }
        val found = repo.searchMemories("receipt").map { it.memoryItem.id }
        assertEquals((130 downTo 31).map { "n$it" }, found)
    }

    @Test
    fun `saved vectors are read a page at a time, each after the last row of the one before`() = runTest {
        val dao = db.chunkDao()
        dao.insertChunks((1..5).map { chunk("c$it", "f", "x") })
        (1..5).forEach { dao.updateEmbedding("c$it", ByteArray(4), "m") }
        val first = dao.getEmbeddingRows(2, 0, "m")
        val second = dao.getEmbeddingRows(2, first.last().rowId, "m")
        val third = dao.getEmbeddingRows(2, second.last().rowId, "m")
        assertEquals(listOf("c1", "c2", "c3", "c4", "c5"), (first + second + third).map { it.id })
    }

    @Test
    fun `vectors of another model are listed for rebuilding but stay in the database`() = runTest {
        val dao = db.chunkDao()
        dao.insertChunks(listOf(chunk("a", "f", "x"), chunk("b", "f", "y")))
        dao.updateEmbedding("a", ByteArray(400) { 1 }, "old")
        dao.updateEmbedding("b", ByteArray(3072) { 2 }, "new")
        assertEquals(listOf("a"), dao.getNeedingEmbedding(10, "new").map { it.id })
        assertEquals(1, dao.getEmbeddingRows(10, 0, "new").size)
        assertEquals("b", dao.getEmbeddingRows(10, 0, "new").single().id)
        assertEquals(1, dao.getEmbeddingRows(10, 0, "old").size)
        assertEquals(400, dao.getChunksForFile("f").first { it.id == "a" }.embeddingBlob!!.size) // not erased
    }
}
