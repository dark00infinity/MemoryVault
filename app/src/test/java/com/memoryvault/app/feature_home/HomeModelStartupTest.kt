package com.memoryvault.app.feature_home

import com.memoryvault.app.core.domain.repository.MemoryRepository
import com.memoryvault.app.ml.model.AiModelManager
import com.memoryvault.app.ml.model.AiModelState
import com.memoryvault.app.ml.rag.LlmService
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeModelStartupTest {
    private val models = mockk<AiModelManager>(relaxed = true)
    private val llm = mockk<LlmService>(relaxed = true)
    private val memories = mockk<MemoryRepository>(relaxed = true)
    private val state = MutableStateFlow<AiModelState>(AiModelState.SearchOnly)

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { models.state } returns state
        every { memories.getRecentMemories(any()) } returns flowOf(emptyList())
        every { memories.getMemoryCount() } returns flowOf(0)
    }

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `only a ready model is prepared and it is prepared once`() {
        HomeViewModel(memories, models, llm, mockk(relaxed = true))
        coVerify(exactly = 0) { llm.prepareModel() }
        state.value = AiModelState.NotDownloaded
        coVerify(exactly = 0) { llm.prepareModel() }
        state.value = AiModelState.Ready
        coVerify(exactly = 1) { llm.prepareModel() }
        state.value = AiModelState.SearchOnly
        state.value = AiModelState.Ready
        coVerify(exactly = 1) { llm.prepareModel() }
    }
}
