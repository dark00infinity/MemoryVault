package com.memoryvault.app.feature_home

import com.memoryvault.app.core.domain.usecase.SearchMemoriesUseCase
import com.memoryvault.app.ml.rag.LlmService
import com.memoryvault.app.ml.rag.RetrievalPipeline
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Typing searches the saved items once the person pauses, not on every keystroke. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchDebounceTest {

    private val scheduler = TestCoroutineScheduler()
    private val search = mockk<SearchMemoriesUseCase>()
    private val pipeline = mockk<RetrievalPipeline>()
    private val llm = mockk<LlmService>(relaxed = true)
    private lateinit var vm: SearchViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
        coEvery { search.invoke(any()) } returns emptyList()
        vm = SearchViewModel(search, pipeline, llm, io.mockk.mockk(relaxed = true)).also { it.searchDelayMs = 300 }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `keystrokes in quick succession search once, for the final text`() {
        vm.onQueryChange("ho")
        scheduler.advanceTimeBy(100)
        vm.onQueryChange("hot")
        scheduler.advanceTimeBy(100)
        vm.onQueryChange("hotel")
        scheduler.advanceTimeBy(299)
        coVerify(exactly = 0) { search.invoke(any()) }
        scheduler.advanceTimeBy(2)
        coVerify(exactly = 1) { search.invoke("hotel") }
        coVerify(exactly = 0) { search.invoke("ho") }
        coVerify(exactly = 0) { search.invoke("hot") }
    }

    @Test
    fun `the progress indicator shows while waiting for the pause`() {
        vm.onQueryChange("hotel")
        assertTrue(vm.uiState.value.isSearching)
        scheduler.advanceTimeBy(400)
        assertEquals(false, vm.uiState.value.isSearching)
    }

    @Test
    fun `clearing the box before the pause cancels the search`() {
        vm.onQueryChange("hotel")
        scheduler.advanceTimeBy(100)
        vm.onQueryChange("")
        scheduler.advanceTimeBy(1_000)
        coVerify(exactly = 0) { search.invoke(any()) }
    }

    @Test
    fun `typing again after a search starts a new wait`() {
        vm.onQueryChange("hotel")
        scheduler.advanceTimeBy(400)
        vm.onQueryChange("hotels")
        scheduler.advanceTimeBy(100)
        coVerify(exactly = 0) { search.invoke("hotels") }
        scheduler.advanceTimeBy(300)
        coVerify(exactly = 1) { search.invoke("hotels") }
    }
}
