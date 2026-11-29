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
import org.junit.Assert.assertFalse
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
    private lateinit var legacyFile: File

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
        manager.legacyExpectedSize = 24
        modelFile = File(File(context.filesDir, "models").apply { mkdirs() }, EmbeddingModelCatalog.FILE_NAME)
        modelFile.delete()
        legacyFile = File(modelFile.parentFile, EmbeddingModelCatalog.LEGACY_FILE_NAME)
        legacyFile.delete()
        db.chunkDao().insertChunks(listOf(ChunkEntity("c1", "text", "f", 0, ByteArray(4), "old-model")))
    }

    @After
    fun tearDown() {
        modelFile.delete()
        legacyFile.delete()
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
    fun `a person who has the first EmbeddingGemma keeps using it until the new model arrives`() = runTest {
        legacyFile.writeBytes(ByteArray(24))
        manager.restore()
        assertEquals(EmbeddingModelState.Ready, manager.state.value)
        verify { engine.useModel(legacyFile) }
        assertEquals(EmbeddingModelCatalog.LEGACY_ID, settings.embeddingModel.first())
    }

    @Test
    fun `when the new model is on the phone it replaces the first one and the old file stays until the rebuild is done`() = runTest {
        legacyFile.writeBytes(ByteArray(24))
        settings.setEmbeddingModel(EmbeddingModelCatalog.LEGACY_ID)
        modelFile.writeBytes(ByteArray(16))
        manager.restore()
        verify { engine.useModel(modelFile) }
        assertEquals(EmbeddingModelCatalog.ID, settings.embeddingModel.first())
        assertTrue("the way back is still there", legacyFile.exists())
        // chunk c1 still has the old model's vector: not finished
        manager.finishMigration()
        assertTrue(legacyFile.exists())
        // after the rebuild every chunk has a vector of the new model
        db.chunkDao().updateEmbedding("c1", ByteArray(4), "new-model")
        manager.finishMigration()
        assertFalse(legacyFile.exists())
    }

    @Test
    fun `the old file is not deleted while the first model is the one in use`() = runTest {
        legacyFile.writeBytes(ByteArray(24))
        settings.setEmbeddingModel(EmbeddingModelCatalog.LEGACY_ID)
        manager.finishMigration()
        assertTrue(legacyFile.exists())
    }

    @Test
    fun `if the new model cannot make a vector the app goes back to the first model and drops the bad file`() = runTest {
        legacyFile.writeBytes(ByteArray(24))
        modelFile.writeBytes(ByteArray(16))
        every { engine.embed(any(), any()) } returns null
        manager.restore()
        assertEquals(EmbeddingModelState.Ready, manager.state.value)
        assertEquals(EmbeddingModelCatalog.LEGACY_ID, settings.embeddingModel.first())
        assertFalse(modelFile.exists())
        assertTrue(legacyFile.exists())
    }

    @Test
    fun `if the new model cannot make a vector and there is no old file the bundled model is used`() = runTest {
        modelFile.writeBytes(ByteArray(16))
        every { engine.embed(any(), any()) } returns null
        manager.restore()
        assertEquals(EmbeddingModelState.NotDownloaded, manager.state.value)
        assertNull(settings.embeddingModel.first())
        assertFalse(modelFile.exists())
    }

    @Test
    fun `the catalog entry looks sane`() {
        assertTrue(EmbeddingModelCatalog.DOWNLOAD_URL.startsWith("https://"))
        assertEquals(64, EmbeddingModelCatalog.SHA256.length)
        assertTrue(EmbeddingModelCatalog.SIZE_BYTES > 100_000_000)
        assertTrue(EmbeddingModelCatalog.FILE_NAME.endsWith(".litertlm"))
    }
}
