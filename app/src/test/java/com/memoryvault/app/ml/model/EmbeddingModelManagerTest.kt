package com.memoryvault.app.ml.model

import android.content.Context
import androidx.room.Room
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import com.memoryvault.app.ml.vector.VectorStore
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmbeddingModelManagerTest {

    private lateinit var context: Context
    private lateinit var db: MemoryVaultDatabase
    private lateinit var settings: SettingsDataStore
    private val engine = mockk<TextEmbedderEngine>(relaxed = true)
    private val vectors = mockk<VectorStore>(relaxed = true)
    private lateinit var manager: EmbeddingModelManager
    private lateinit var modelFile: File

    private var currentModel = "old-model"

    @Before
    fun setUp() = runTest {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, MemoryVaultDatabase::class.java).allowMainThreadQueries().build()
        settings = SettingsDataStore(context)
        settings.setEmbeddingModel(null)
        // the engine reports whichever model it was last told to use
        every { engine.modelId } answers { currentModel }
        every { engine.useModel(any()) } answers { currentModel = if (firstArg<File?>() == null) "old-model" else "new-model" }
        manager = EmbeddingModelManager(context, settings, engine, db.chunkDao(), vectors)
        manager.expectedSize = 16
        modelFile = File(File(context.filesDir, "models").apply { mkdirs() }, EmbeddingModelCatalog.FILE_NAME)
        modelFile.delete()
        db.chunkDao().insertChunks(listOf(ChunkEntity("c1", "text", "f", 0, ByteArray(4), "old-model")))
    }

    @After
    fun tearDown() {
        modelFile.delete()
        db.close()
    }

    @Test
    fun `with nothing downloaded the bundled model stays and vectors are kept`() = runTest {
        manager.restore()
        assertEquals(EmbeddingModelState.NotDownloaded, manager.state.value)
        verify(exactly = 0) { engine.useModel(any()) }
        assertEquals(0, db.chunkDao().countNeedingEmbedding("old-model"))
    }

    @Test
    fun `a downloaded model that was never switched to is switched to and the old vectors wait to be rebuilt`() = runTest {
        modelFile.writeBytes(ByteArray(16))
        manager.restore()
        assertEquals(EmbeddingModelState.Ready, manager.state.value)
        verify { engine.useModel(modelFile) }
        coVerify { vectors.deleteAll() }
        assertEquals(1, db.chunkDao().countNeedingEmbedding("new-model"))
        // the old vector is still there: nothing is lost if the rebuild is interrupted
        assertEquals(4, db.chunkDao().getChunksWithEmbeddings().single().embeddingBlob!!.size)
        assertEquals(EmbeddingModelCatalog.ID, settings.embeddingModel.first())
    }

    @Test
    fun `when the switch was already made the model is used and nothing needs rebuilding`() = runTest {
        modelFile.writeBytes(ByteArray(16))
        settings.setEmbeddingModel(EmbeddingModelCatalog.ID)
        db.chunkDao().updateEmbedding("c1", ByteArray(4), "new-model")
        manager.restore()
        assertEquals(EmbeddingModelState.Ready, manager.state.value)
        verify { engine.useModel(modelFile) }
        assertEquals(0, db.chunkDao().countNeedingEmbedding("new-model"))
    }

    @Test
    fun `if the model file has gone the bundled model is used again and its vectors are rebuilt`() = runTest {
        settings.setEmbeddingModel(EmbeddingModelCatalog.ID)
        db.chunkDao().updateEmbedding("c1", ByteArray(4), "new-model")
        manager.restore()
        assertEquals(EmbeddingModelState.NotDownloaded, manager.state.value)
        verify { engine.useModel(null) }
        assertNull(settings.embeddingModel.first())
        assertEquals(1, db.chunkDao().countNeedingEmbedding("old-model"))
    }

    @Test
    fun `a partly downloaded file is not taken for the model`() = runTest {
        modelFile.writeBytes(ByteArray(7))
        manager.restore()
        assertEquals(EmbeddingModelState.NotDownloaded, manager.state.value)
        verify(exactly = 0) { engine.useModel(any()) }
    }

    @Test
    fun `reindex progress counts chunks that already have a vector from the current model`() = runTest {
        assertEquals(1 to 1, manager.reindexProgress.first())
        db.chunkDao().insertChunks(listOf(ChunkEntity("c2", "more text", "f", 1, null)))
        assertEquals(1 to 2, manager.reindexProgress.first())
        db.chunkDao().updateEmbedding("c1", ByteArray(4), "some-other-model")
        assertEquals(0 to 2, manager.reindexProgress.first())
    }

    @Test
    fun `the catalog entry looks sane`() {
        assertTrue(EmbeddingModelCatalog.DOWNLOAD_URL.startsWith("https://"))
        assertEquals(64, EmbeddingModelCatalog.SHA256.length)
        assertTrue(EmbeddingModelCatalog.SIZE_BYTES > 100_000_000)
    }
}
