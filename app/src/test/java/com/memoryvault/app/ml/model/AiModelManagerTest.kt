package com.memoryvault.app.ml.model

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.data.repository.ModelCatalog
import com.memoryvault.app.core.domain.repository.ModelRepository
import com.memoryvault.app.ml.llm.TextGenerator
import com.memoryvault.app.ml.rag.LlmService
import androidx.work.WorkManager
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.util.ReflectionHelpers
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
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", realAbis)
        modelsDir.deleteRecursively()
    }

    private val workManager = mockk<WorkManager>(relaxed = true)

    private fun startManager() = AiModelManager(context, models, SettingsDataStore(context), llm, workManager, ModelDownloader())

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
    fun `download addresses are pinned, not main or latest`() {
        val urls = listOf(ModelCatalog.GEMMA.downloadUrl, ModelCatalog.GEMMA_GPU.downloadUrl, EmbeddingModelCatalog.DOWNLOAD_URL)
        for (url in urls) {
            assertFalse("$url follows a moving target", url.contains("/main/") || url.contains("/latest/"))
        }
        // The language model: a full 40-character commit of the repository.
        assertTrue(Regex("/resolve/[0-9a-f]{40}/").containsMatchIn(ModelCatalog.GEMMA.downloadUrl))
        // The search model: a full commit of the repository as well.
        assertTrue(Regex("/resolve/[0-9a-f]{40}/").containsMatchIn(EmbeddingModelCatalog.DOWNLOAD_URL))
    }

    @Test
    fun `every catalog entry carries a pinned checksum`() {
        for (model in ModelCatalog.CATALOG) {
            assertTrue("${model.id} has no checksum", Regex("[0-9a-f]{64}").matches(model.expectedSha256))
        }
        assertTrue(Regex("[0-9a-f]{64}").matches(EmbeddingModelCatalog.SHA256))
    }

    @Test
    fun `the catalog points at the LiteRT-LM model`() {
        assertTrue(ModelCatalog.GEMMA.downloadUrl.endsWith(".litertlm"))
        assertTrue(ModelCatalog.GEMMA.expectedSha256.length == 64)
        assertTrue(ModelCatalog.GEMMA.sizeBytes > 2_000_000_000L)
    }

    @Test
    fun `download hands the work to the foreground worker`() {
        // A phone that can run the model: Robolectric reports 0 bytes of memory unless told otherwise.
        pretendToBeAnArm64Phone(totalMem = 8_000_000_000L)
        // The one thing the test cannot fake is free space on the machine running it.
        Assume.assumeTrue(
            "this machine has less free disk than the model needs",
            DownloadPolicy.hasEnoughSpace(modelsDir.usableSpace, 0L, ModelCatalog.GEMMA.sizeBytes),
        )
        val manager = startManager()
        waitUntil { manager.state.value == AiModelState.NotDownloaded }
        manager.download()
        val state = manager.state.value
        assertTrue("the download should have started, but the state is $state", state is AiModelState.Downloading || state is AiModelState.WaitingForNetwork)
        verify { workManager.enqueueUniqueWork(AiModelDownloadWorker.NAME, any(), any<androidx.work.OneTimeWorkRequest>()) }
    }

    @Test
    fun `a phone with too little memory is refused before anything is queued`() {
        pretendToBeAnArm64Phone(totalMem = 3_000_000_000L)
        val manager = startManager()
        waitUntil { manager.state.value == AiModelState.NotDownloaded }
        manager.download()
        assertEquals(AiModelState.Failed(UserMessage.DEVICE_LOW_MEMORY), manager.state.value)
        verify(exactly = 0) { workManager.enqueueUniqueWork(any(), any(), any<androidx.work.OneTimeWorkRequest>()) }
    }

    private val realAbis: Array<String> = Build.SUPPORTED_ABIS

    private fun pretendToBeAnArm64Phone(totalMem: Long) {
        Shadows.shadowOf(context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
            .setMemoryInfo(ActivityManager.MemoryInfo().apply { this.totalMem = totalMem })
        ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", arrayOf("arm64-v8a"))
    }

    @Test
    fun `removing the model stops the download and deletes the partial file`() {
        val part = File(modelsDir, "${ModelCatalog.GEMMA_GPU.id}.${TextGenerator.LITERT_EXTENSION}.part").apply { writeBytes(ByteArray(8)) }
        val validator = File(part.path + ModelDownloader.VALIDATOR_SUFFIX).apply { writeText("\"etag\"") }
        val manager = startManager()
        manager.delete()
        waitUntil { !part.exists() && !validator.exists() }
        verify { workManager.cancelUniqueWork(AiModelDownloadWorker.NAME) }
        assertFalse(part.exists())
        assertFalse(validator.exists())
        assertEquals(AiModelState.NotDownloaded, manager.state.value)
    }

    @Test
    fun `a model already on disk is reported ready without downloading again`() {
        current.writeBytes(ByteArray(8))
        val manager = startManager()
        val installed = runBlocking { manager.runDownload() }
        assertTrue(installed)
        assertEquals(AiModelState.Ready, manager.state.value)
    }

    private val gpuFile get() = File(modelsDir, "${ModelCatalog.GEMMA_GPU.id}.${TextGenerator.LITERT_EXTENSION}")

    /** The call LlmService makes when the GPU file cannot start. */
    private fun startManagerAndCaptureGpuFailure(): Pair<AiModelManager, () -> Unit> {
        val failure = ArrayList<(() -> Unit)?>()
        io.mockk.every { llm.onGpuFileFailed = captureNullable(failure) } just io.mockk.Runs
        val manager = startManager()
        return manager to { failure.last()!!.invoke() }
    }

    @Test
    fun `a new install gets the GPU file`() {
        val manager = startManager()
        waitUntil { manager.state.value == AiModelState.NotDownloaded }
        assertEquals(ModelCatalog.GEMMA_GPU.sizeBytes, manager.sizeBytes)
        assertEquals(AnswerModelChoice.GPU_FILE, manager.options.value.choice)
    }

    @Test
    fun `the GPU file is pinned to its size and checksum`() {
        assertEquals(2_008_432_640L, ModelCatalog.GEMMA_GPU.sizeBytes)
        assertEquals(64, ModelCatalog.GEMMA_GPU.expectedSha256.length)
        assertTrue(ModelCatalog.isGpuOnly(gpuFile.path))
        assertFalse(ModelCatalog.isGpuOnly(current.path))
    }

    @Test
    fun `an install with the general file keeps it and is offered the switch`() {
        current.writeBytes(ByteArray(8))
        val manager = startManager()
        waitUntil { manager.state.value == AiModelState.Ready && manager.options.value.canSwitchToGpuFile }
        assertEquals(AiModelState.Ready, manager.state.value)
        assertEquals(AnswerModelChoice.GENERAL_FILE, manager.options.value.choice)
        assertTrue(manager.options.value.canSwitchToGpuFile)
        assertTrue("the file stays", current.exists())
    }

    @Test
    fun `moving to the GPU file never deletes the general file`() {
        current.writeBytes(ByteArray(8))
        gpuFile.writeBytes(ByteArray(4))
        val manager = startManager()
        waitUntil { manager.state.value == AiModelState.Ready }
        manager.useGpuFile()
        waitUntil { manager.options.value.choice == AnswerModelChoice.GPU_FILE && manager.options.value.unusedFileBytes > 0 }
        assertEquals(8L, manager.options.value.unusedFileBytes)
        assertTrue(current.exists())
        manager.deleteUnusedFile()
        waitUntil { !current.exists() }
        assertFalse("only when asked", current.exists())
        assertTrue(gpuFile.exists())
    }

    @Test
    fun `a GPU failure asks for a choice, and the choice is remembered`() {
        gpuFile.writeBytes(ByteArray(8))
        val (manager, gpuFails) = startManagerAndCaptureGpuFailure()
        waitUntil { manager.state.value == AiModelState.Ready }
        gpuFails()
        assertTrue(manager.options.value.needsFallbackChoice)
        manager.useSearchOnly()
        waitUntil { manager.state.value == AiModelState.SearchOnly }
        assertEquals(AiModelState.SearchOnly, manager.state.value)
        assertFalse(manager.options.value.needsFallbackChoice)

        val again = startManager()
        waitUntil { again.state.value == AiModelState.SearchOnly }
        assertEquals("kept after a restart", AiModelState.SearchOnly, again.state.value)
        assertFalse(again.options.value.needsFallbackChoice)
    }

    @Test
    fun `an unanswered choice comes back after a restart`() {
        gpuFile.writeBytes(ByteArray(8))
        val (manager, gpuFails) = startManagerAndCaptureGpuFailure()
        waitUntil { manager.state.value == AiModelState.Ready }
        gpuFails()
        val again = startManager()
        waitUntil { again.options.value.needsFallbackChoice }
        assertTrue(again.options.value.needsFallbackChoice)
    }

    @Test
    fun `a successful automatic retry clears the old GPU failure`() {
        gpuFile.writeBytes(ByteArray(8))
        val ready = ArrayList<(() -> Unit)?>()
        io.mockk.every { llm.onGpuFileReady = captureNullable(ready) } just io.mockk.Runs
        val (manager, gpuFails) = startManagerAndCaptureGpuFailure()
        waitUntil { manager.state.value == AiModelState.Ready }
        gpuFails()
        assertTrue(manager.options.value.needsFallbackChoice)
        ready.last()!!.invoke()
        assertFalse(manager.options.value.needsFallbackChoice)
    }

    @Test
    fun `the general file already on the phone needs no download after a GPU failure`() {
        current.writeBytes(ByteArray(8))
        gpuFile.writeBytes(ByteArray(8))
        context.getSharedPreferences("answer_model", Context.MODE_PRIVATE).edit().putString("choice", "GPU_FILE").commit()
        val (manager, gpuFails) = startManagerAndCaptureGpuFailure()
        waitUntil { manager.state.value == AiModelState.Ready }
        gpuFails()
        manager.useGeneralFile()
        waitUntil { manager.options.value.choice == AnswerModelChoice.GENERAL_FILE }
        waitUntil { manager.state.value == AiModelState.Ready }
        assertEquals(AiModelState.Ready, manager.state.value)
        verify(exactly = 0) { workManager.enqueueUniqueWork(any(), any(), any<androidx.work.OneTimeWorkRequest>()) }
    }

    @Test
    fun `cancelling keeps the partial file for a later resume`() {
        pretendToBeAnArm64Phone(totalMem = 8_000_000_000L)
        val part = File(gpuFile.path + ".part").apply { writeBytes(ByteArray(8)) }
        val manager = startManager()
        waitUntil { manager.state.value == AiModelState.NotDownloaded }
        manager.cancelDownload()
        verify { workManager.cancelUniqueWork(AiModelDownloadWorker.NAME) }
        assertEquals(AiModelState.NotDownloaded, manager.state.value)
        assertTrue(part.exists())
    }

    @Test
    fun `a download cut off by a stopped app goes on at the next start`() {
        pretendToBeAnArm64Phone(totalMem = 8_000_000_000L)
        context.getSharedPreferences("answer_model", Context.MODE_PRIVATE).edit().putBoolean("download_active", true).commit()
        val manager = startManager()
        waitUntil { manager.state.value != AiModelState.NotDownloaded }
        verify { workManager.enqueueUniqueWork(AiModelDownloadWorker.NAME, any(), any<androidx.work.OneTimeWorkRequest>()) }
    }

    @Test
    fun `choosing mobile data replaces the request that waits for Wi-Fi`() {
        pretendToBeAnArm64Phone(totalMem = 8_000_000_000L)
        val manager = startManager()
        waitUntil { manager.state.value == AiModelState.NotDownloaded }
        manager.useMobileDataNow()
        assertTrue(manager.allowsMobileData())
        verify { workManager.enqueueUniqueWork(AiModelDownloadWorker.NAME, androidx.work.ExistingWorkPolicy.REPLACE, any<androidx.work.OneTimeWorkRequest>()) }
    }
}
