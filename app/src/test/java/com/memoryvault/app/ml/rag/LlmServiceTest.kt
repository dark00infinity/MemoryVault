package com.memoryvault.app.ml.rag

import android.content.Context
import com.memoryvault.app.R
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.repository.ModelRepository
import com.memoryvault.app.ml.llm.TextGenerator
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The decisions LlmService makes around the model, with a fake model: the no-answer marker, the check of values against
 * the saved text, stopping, and a model that hangs (the watchdog). The first direct tests of this class.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class LlmServiceTest {

    /** A model that says what it is told to, optionally pauses first, or never says anything. */
    private class FakeModel(private val pieces: List<String> = emptyList(), private val hang: Boolean = false) : TextGenerator {
        override var isLoaded = false
        var stops = 0
        var prompts = ArrayList<String>()
        val constraints = ArrayList<com.memoryvault.app.ml.llm.OutputConstraint?>()
        override suspend fun load(path: String, withVision: Boolean): Boolean { isLoaded = true; return true }
        override suspend fun unload() { isLoaded = false }
        override fun generate(system: String, prompt: String, maxTokens: Int, greedy: Boolean, constraint: com.memoryvault.app.ml.llm.OutputConstraint?): Flow<String> = flow {
            constraints.add(constraint)
            prompts.add(prompt)
            if (hang) awaitCancellation()
            pieces.forEach { emit(it) }
        }
        override fun stop() { stops++ }
    }

    private lateinit var context: Context
    private lateinit var service: LlmService

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        // A mock, not the real store: its DataStore is one per process and would tie other Robolectric tests to this one's folder.
        val settings = mockk<SettingsDataStore>(relaxed = true)
        every { settings.activeModelId } returns flowOf(null)
        service = LlmService(context, mockk<ModelRepository>(relaxed = true), settings)
        service.limitsFor = { WatchdogLimits(firstTokenMillis = 500, betweenTokensMillis = 200) }
    }

    private suspend fun ready(model: FakeModel) {
        service.generatorOverride = model
        assertTrue(service.loadModel("fake.litertlm"))
    }

    private fun request(
        prompt: String = "<context>\n[1] (Source: rent.txt, saved 1 Oct 2026)\nRent is Rs 18,500, due on the 1st.\n\n</context>\n\nQuestion: how much is the rent",
        evidence: String = "",
        chunkText: String = "Rent is Rs 18,500, due on the 1st.",
    ) = AnswerRequest(
        prompt = prompt, question = "how much is the rent", evidence = evidence,
        chunks = listOf(Chunk(id = "c1", text = chunkText, fileId = "f1", chunkIndex = 0)),
        focusWords = listOf("rent"),
    )

    private suspend fun answer(request: AnswerRequest) = service.generateStream(request).toList().joinToString("")

    @Test
    fun `an answer from the model is shown`() = runTest {
        ready(FakeModel(listOf("Your rent is ", "Rs 18,500", ".")))
        assertEquals("Your rent is Rs 18,500.", answer(request()))
    }

    @Test
    fun `the no answer marker gives the not found message`() = runTest {
        ready(FakeModel(listOf("NO_", "ANSWER")))
        assertEquals(service.notFoundMessage, answer(request()))
    }

    @Test
    fun `a reply that merely starts like the marker is shown in full`() = runTest {
        ready(FakeModel(listOf("NO", "TE: the rent is Rs 18,500.")))
        assertEquals("NOTE: the rent is Rs 18,500.", answer(request()))
    }

    @Test
    fun `an amount that is not in the saved text is not shown`() = runTest {
        ready(FakeModel(listOf("Your rent is Rs 20,000.")))
        val shown = answer(request())
        assertFalse("the invented amount must not reach the person: $shown", shown.contains("20,000"))
        // The model's own sentence is replaced by what the saved text says, or by "not found" when it has no fitting sentence.
        assertFalse(shown.startsWith("Your rent is"))
    }

    @Test
    fun `a rejected value is not written to the log`() = runTest {
        org.robolectric.shadows.ShadowLog.clear()
        ready(FakeModel(listOf("Your rent is Rs 91,357.")))
        answer(request())
        val logged = org.robolectric.shadows.ShadowLog.getLogs().map { it.msg }
        assertTrue(logged.any { it.startsWith("Answer rejected") })
        assertFalse(logged.any { "91357" in it || "91,357" in it })
    }

    @Test
    fun `an amount copied from the instructions is not taken as evidence`() = runTest {
        // The example in the system prompt says Rs 20,000; only the evidence counts.
        val prompt = "Example: Rent is Rs 20,000, due on the 1st.\n\n<context>\n[1] Rent is Rs 18,500.\n</context>\n\nQuestion: rent"
        ready(FakeModel(listOf("Your rent is Rs 20,000.")))
        val shown = answer(request(prompt = prompt, evidence = "<context>\n[1] Rent is Rs 18,500.\n</context>\n\nQuestion: rent"))
        assertFalse(shown.contains("20,000"))
    }

    @Test
    fun `without a model the closest text is shown and says why`() = runTest {
        // No model loaded at all.
        val shown = answer(request())
        assertTrue(shown.contains("18,500"))
        assertTrue(shown.contains(context.getString(R.string.answer_closest_text, "").trim().take(20)))
    }

    @Test
    fun `a model that never answers is stopped and the saved text is shown`() = runTest {
        val model = FakeModel(hang = true)
        ready(model)
        val shown = answer(request())
        assertEquals("the model was told to stop", 1, model.stops)
        assertTrue("the person still gets the saved text: $shown", shown.contains("18,500"))
        assertTrue(shown.startsWith(context.getString(R.string.answer_took_too_long, "").trim().take(20)))
        // The model stays loaded for the next question.
        assertTrue(service.isModelLoaded())
    }

    @Test
    fun `a model that hangs on a question with nothing to show says so plainly`() = runTest {
        ready(FakeModel(hang = true))
        val shown = answer(request(chunkText = "completely unrelated words"))
        assertEquals(context.getString(R.string.answer_took_too_long_nothing), shown)
    }

    @Test
    fun `stopping the generation ends the answer without a result`() = runTest {
        val model = FakeModel(listOf("Your rent is Rs 18,500."))
        ready(model)
        service.stopGeneration()
        // stopGeneration only sets a flag for the next stream when none is running; a new request clears it.
        assertEquals("Your rent is Rs 18,500.", answer(request()))
        assertEquals("the stop reached the model", 1, model.stops)
    }

    @Test
    fun `judgements are asked under a format only when that is switched on`() = runTest {
        val model = FakeModel(listOf("MANY"))
        ready(model)
        assertTrue(service.asksForSeveral("which bills are due this week"))
        assertEquals(listOf<com.memoryvault.app.ml.llm.OutputConstraint?>(null), model.constraints)

        service.constrainedJudgements = true
        service.unloadModel() // a model that is already loaded is kept, so switch to the new one explicitly
        val constrained = FakeModel(listOf("OTHER"))
        ready(constrained)
        assertFalse(service.asksOnlyForList("which movie did I watch last week"))
        assertTrue(service.asksForSeveral("which bills are due this week").not())
        assertEquals(
            listOf(
                com.memoryvault.app.ml.llm.OutputConstraint.Regex("(LIST|OTHER)"),
                com.memoryvault.app.ml.llm.OutputConstraint.Regex("(ONE|MANY)"),
            ),
            constrained.constraints,
        )
    }

    @Test
    fun `on a phone that does not keep the model warm it is freed after a while`() = runTest {
        service.ramTier = { com.memoryvault.app.ml.model.DeviceSupport.Tier.ON_DEMAND }
        service.idleUnloadMillis = 150
        ready(FakeModel(listOf("Your rent is Rs 18,500.")))
        assertEquals("Your rent is Rs 18,500.", answer(request()))
        assertTrue("still loaded right after the answer", service.isModelLoaded())
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { kotlinx.coroutines.delay(700) }
        assertFalse("freed after the idle time", service.isModelLoaded())
    }

    @Test
    fun `on a phone with plenty of memory the model stays loaded`() = runTest {
        service.ramTier = { com.memoryvault.app.ml.model.DeviceSupport.Tier.WARM }
        service.idleUnloadMillis = 100
        ready(FakeModel(listOf("Your rent is Rs 18,500.")))
        answer(request())
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { kotlinx.coroutines.delay(500) }
        assertTrue(service.isModelLoaded())
        assertTrue(service.keepsModelWarm())
    }

    @Test
    fun `only phones with plenty of memory load the model while the person types`() {
        service.ramTier = { com.memoryvault.app.ml.model.DeviceSupport.Tier.ON_DEMAND }
        assertFalse(service.keepsModelWarm())
        service.ramTier = { com.memoryvault.app.ml.model.DeviceSupport.Tier.SEARCH_ONLY }
        assertFalse(service.keepsModelWarm())
    }

    @Test
    fun `the model is freed when the system runs short of memory and loads again for the next question`() = runTest {
        service.ramTier = { com.memoryvault.app.ml.model.DeviceSupport.Tier.WARM }
        val model = FakeModel(listOf("Your rent is Rs 18,500."))
        ready(model)
        service.onMemoryPressure()
        assertFalse(service.isModelLoaded())
        // The next question loads it again (the fake loads on request).
        assertTrue(service.loadModel("fake.litertlm"))
        assertEquals("Your rent is Rs 18,500.", answer(request()))
    }

    @Test
    fun `a listing is answered without the model`() = runTest {
        val model = FakeModel(listOf("should not be used"))
        ready(model)
        val listing = com.memoryvault.app.core.domain.model.SavedListing(listOf("a.txt", "b.txt"), 0L..1L)
        val shown = service.generateStream(AnswerRequest("unused", "what did I save", listing = listing)).toList().joinToString("")
        assertTrue(shown.contains("a.txt") && shown.contains("b.txt"))
        assertEquals(0, model.prompts.size)
    }

    @Test
    fun `when an invented figure is rejected on a multiline screenshot without periods, the best passage is shown`() = runTest {
        val chunk = "Uber Trip\nSubtotal Rs 18,500\nGrand Total Rs 18,500"
        ready(FakeModel(listOf("The total fare is Rs 99,999.")))
        val req = request(
            prompt = "<context>\n[1] (Source: uber.jpg)\n$chunk\n\n</context>\n\nQuestion: how much is the rent",
            chunkText = chunk,
        ).copy(question = "how much was the total fare", focusWords = listOf("uber", "total", "fare"))
        val shown = answer(req)
        assertFalse("invented amount must be rejected: $shown", shown.contains("99,999"))
        assertTrue("passage fallback should surface the real fare: $shown", shown.contains("18,500"))
    }

    @Test
    fun `image captioner describe passes prepared JPEG bytes to a vision-capable model`() = runTest {
        val visionCalls = ArrayList<Int>()
        val loadedVisionFlags = ArrayList<Boolean>()
        val visionModel = object : TextGenerator {
            override var isLoaded = false
            override val supportsVision = true
            override suspend fun load(path: String, withVision: Boolean): Boolean {
                loadedVisionFlags.add(withVision)
                isLoaded = true
                return true
            }
            override suspend fun unload() { isLoaded = false }
            override fun generate(
                system: String,
                prompt: String,
                maxTokens: Int,
                greedy: Boolean,
                constraint: com.memoryvault.app.ml.llm.OutputConstraint?,
            ): Flow<String> = flow {}
            override fun describeImage(system: String, jpegBytes: ByteArray, prompt: String, maxTokens: Int): Flow<String> = flow {
                visionCalls.add(jpegBytes.size)
                emit("A blue coffee mug sitting on a wooden desk.")
            }
            override fun stop() {}
        }
        service.generatorOverride = visionModel
        assertTrue(service.loadModel("fake-vision.litertlm"))
        assertEquals(listOf(false), loadedVisionFlags)
        val bmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        val jpeg = java.io.ByteArrayOutputStream().also {
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it)
        }.toByteArray()
        bmp.recycle()

        val caption = service.describe(jpeg)
        assertEquals(1, visionCalls.size)
        assertEquals("A blue coffee mug sitting on a wooden desk.", caption)
    }
}
