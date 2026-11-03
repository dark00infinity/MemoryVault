package com.memoryvault.app.ml.rag

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GenerationWatchdogTest {

    private val limits = WatchdogLimits(firstTokenMillis = 1_000, betweenTokensMillis = 200)

    @Test
    fun `a model that answers in time passes every piece through`() = runTest {
        var stopped = 0
        val out = flow {
            delay(900) // slow but within the first-token limit
            emit("a")
            delay(150)
            emit("b")
            emit("c")
        }.withWatchdog(limits) { stopped++ }.toList()
        assertEquals(listOf("a", "b", "c"), out)
        assertEquals(0, stopped)
    }

    @Test
    fun `a model that never starts is stopped after the first token limit`() = runTest {
        var stopped = 0
        try {
            flow<String> { awaitCancellation() }.withWatchdog(limits) { stopped++ }.toList()
            fail("should have stalled")
        } catch (e: GenerationStalledException) {
            assertTrue(e.firstToken)
            assertEquals(1_000, e.waitedMillis)
        }
        assertEquals(1, stopped)
        assertEquals("virtual time: no more than the limit was waited", 1_000L, testScheduler.currentTime)
    }

    @Test
    fun `a model that stops half way is stopped after the gap limit`() = runTest {
        var stopped = 0
        val seen = ArrayList<String>()
        try {
            flow {
                emit("a")
                emit("b")
                awaitCancellation()
            }.withWatchdog(limits) { stopped++ }.collect { seen.add(it) }
            fail("should have stalled")
        } catch (e: GenerationStalledException) {
            assertFalse(e.firstToken)
            assertEquals(200, e.waitedMillis)
        }
        assertEquals("what arrived before the stall was passed on", listOf("a", "b"), seen)
        assertEquals(1, stopped)
    }

    @Test
    fun `the limit between pieces is measured from the last piece, not from the start`() = runTest {
        val out = flow {
            repeat(10) {
                delay(150) // ten gaps of 150 ms: 1.5 s in all, each one inside the 200 ms limit
                emit(it)
            }
        }.withWatchdog(WatchdogLimits(1_000, 200)) { fail("must not stall") }.toList()
        assertEquals((0 until 10).toList(), out)
    }

    @Test
    fun `an error in the model passes through unchanged`() = runTest {
        try {
            flow {
                emit("a")
                throw IllegalStateException("native crash")
            }.withWatchdog(limits) { fail("not a stall") }.toList()
            fail("should have failed")
        } catch (e: IllegalStateException) {
            assertEquals("native crash", e.message)
        }
    }

    @Test
    fun `a collector that goes away cancels the model`() = runTest {
        val cancelled = CompletableDeferred<Boolean>()
        val job = launch {
            flow<String> {
                try {
                    emit("a")
                    awaitCancellation()
                } catch (e: CancellationException) {
                    cancelled.complete(true)
                    throw e
                }
            }.withWatchdog(WatchdogLimits(60_000, 60_000)) { }.collect { }
        }
        runCurrent()
        job.cancel()
        runCurrent()
        assertTrue(cancelled.isCompleted && cancelled.await())
    }

    @Test
    fun `an empty reply ends normally`() = runTest {
        assertEquals(emptyList<String>(), flow<String> { }.withWatchdog(limits) { fail("not a stall") }.toList())
    }

    @Test
    fun `the limits are longer for the slower runtimes`() {
        val gpu = WatchdogLimits.forRuntime(gpu = true, llamaCpp = false)
        val cpu = WatchdogLimits.forRuntime(gpu = false, llamaCpp = false)
        val llama = WatchdogLimits.forRuntime(gpu = false, llamaCpp = true)
        assertEquals(20_000, gpu.firstTokenMillis)
        assertEquals(60_000, cpu.firstTokenMillis)
        assertTrue(llama.firstTokenMillis > cpu.firstTokenMillis && llama.betweenTokensMillis > cpu.betweenTokensMillis)
        assertEquals(10_000, gpu.betweenTokensMillis)
    }

    @Test
    fun `advancing time just short of the limit does not stall`() = runTest {
        var stalled = false
        val job = launch {
            try {
                flow<String> { awaitCancellation() }.withWatchdog(limits) { }.toList()
            } catch (e: GenerationStalledException) {
                stalled = true
            }
        }
        advanceTimeBy(999)
        runCurrent()
        assertFalse(stalled)
        advanceTimeBy(2)
        runCurrent()
        assertTrue(stalled)
        job.join()
    }
}
