package com.memoryvault.app.core.data

import androidx.room.Room
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.DatabaseHealth
import com.memoryvault.app.core.data.room.MemoryEntity
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DatabaseHealthTest {

    private lateinit var db: MemoryVaultDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MemoryVaultDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun memory(id: String, status: String) = db.memoryDao().insertMemory(
        MemoryEntity(
            id = id, filename = "$id.txt", title = id, uploadDate = 1, modifiedDate = 1, mimeType = "text/plain", size = 1, tags = "",
            userNote = "", ocrText = "", extractedText = "", chunkIds = "", localPath = "", status = status, type = "TEXT", errorMessage = "",
        ),
    )

    @Test
    fun `an empty database is sound`() {
        val report = DatabaseHealth.check(db, "model")
        assertTrue(report.sound)
        assertEquals(0, report.items)
        assertEquals(0, report.chunks)
    }

    @Test
    fun `chunks whose item is gone are reported`() = runTest {
        memory("m1", "READY")
        db.chunkDao().insertChunks(
            listOf(ChunkEntity("c1", "kept", "m1", 0, null), ChunkEntity("c2", "orphan", "deleted-item", 0, null)),
        )
        val report = DatabaseHealth.check(db, "model")
        assertEquals(1, report.orphanChunks)
        assertFalse(report.sound)
        assertEquals(2, report.chunks)
    }

    @Test
    fun `items still being processed and chunks without a vector are counted`() = runTest {
        memory("m1", "PROCESSING")
        memory("m2", "READY")
        db.chunkDao().insertChunks(listOf(ChunkEntity("c1", "a", "m1", 0, null), ChunkEntity("c2", "b", "m2", 0, ByteArray(4), "model")))
        val report = DatabaseHealth.check(db, "model")
        assertEquals(1, report.itemsStillProcessing)
        assertEquals("only the chunk with no vector is due", 1, report.chunksWithoutVector)
        assertTrue(report.sound)
    }

    @Test
    fun `a vector from another model counts as due for re-embedding`() = runTest {
        memory("m1", "READY")
        db.chunkDao().insertChunks(listOf(ChunkEntity("c1", "a", "m1", 0, ByteArray(4), "old-model")))
        assertEquals(1, DatabaseHealth.check(db, "new-model").chunksWithoutVector)
        assertEquals(0, DatabaseHealth.check(db, "old-model").chunksWithoutVector)
    }
}
