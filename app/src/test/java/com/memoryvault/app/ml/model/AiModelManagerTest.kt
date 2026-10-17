package com.memoryvault.app.ml.model

import android.content.Context
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.data.repository.ModelCatalog
import com.memoryvault.app.core.domain.repository.ModelRepository
import com.memoryvault.app.ml.llm.TextGenerator
import com.memoryvault.app.ml.rag.LlmService
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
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
class AiModelManagerTest {

    private lateinit var context: Context
    private lateinit var modelsDir: File
    private val models = mockk<ModelRepository>(relaxed = true)
    private val llm = mockk<LlmService>(relaxed = true)

    private val current get() = File(modelsDir, "${ModelCatalog.GEMMA.id}.${TextGenerator.LITERT_EXTENSION}")

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        modelsDir = File(context.filesDir, "models").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun tearDown() {
        modelsDir.deleteRecursively()
    }

    private fun startManager() = AiModelManager(context, models, SettingsDataStore(context), llm)

    /** The manager looks at the disk on a background thread when it is created. */
    private fun waitUntil(condition: () -> Boolean) = runBlocking {
        repeat(100) { if (!condition()) delay(50) }
    }

    @Test
    fun `an old llama cpp model is deleted once the current model is in place`() {
        current.writeBytes(ByteArray(8))
        val oldModel = File(modelsDir, "gemma-4-e2b-it-q4km.gguf").apply { writeBytes(ByteArray(8)) }
        val oldPart = File(modelsDir, "gemma-4-e2b-it-q4km.gguf.part").apply { writeBytes(ByteArray(8)) }
        startManager()
        waitUntil { !oldModel.exists() && !oldPart.exists() }
        assertFalse(oldModel.exists())
        assertFalse(oldPart.exists())
        assertTrue("the current model must stay", current.exists())
    }

    @Test
    fun `an old model is kept while the current one has not been downloaded`() {
        val oldModel = File(modelsDir, "gemma-4-e2b-it-q4km.gguf").apply { writeBytes(ByteArray(8)) }
        startManager()
        runBlocking { delay(500) }
        assertTrue("it may still be the only working model", oldModel.exists())
    }

    @Test
    fun `the catalog points at the LiteRT-LM model`() {
        assertTrue(ModelCatalog.GEMMA.downloadUrl.endsWith(".litertlm"))
        assertTrue(ModelCatalog.GEMMA.expectedSha256!!.length == 64)
        assertTrue(ModelCatalog.GEMMA.sizeBytes > 2_000_000_000L)
    }
}
