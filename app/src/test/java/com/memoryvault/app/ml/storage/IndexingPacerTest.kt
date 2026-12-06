package com.memoryvault.app.ml.storage

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class IndexingPacerTest {

    @Test
    fun `rests once after every batch`() = runTest {
        val pacer = IndexingPacer(batch = 10, pauseMillis = 2_000)
        repeat(25) { pacer.paced { } }
        assertEquals(4_000, currentTime)
    }

    @Test
    fun `a single item does not wait`() = runTest {
        val pacer = IndexingPacer(batch = 10, pauseMillis = 2_000)
        pacer.paced { }
        assertEquals(0, currentTime)
    }

    @Test
    fun `a batch of chunks counts for its size`() = runTest {
        val pacer = IndexingPacer(batch = 10, pauseMillis = 2_000)
        pacer.paced(items = 20) { }
        assertEquals(2_000, currentTime)
    }

    @Test
    fun `items run one at a time`() = runTest {
        val pacer = IndexingPacer(batch = 100, pauseMillis = 0)
        val running = AtomicInteger()
        val most = AtomicInteger()
        (1..8).map {
            async {
                pacer.paced {
                    most.updateAndGet { top -> maxOf(top, running.incrementAndGet()) }
                    delay(10)
                    running.decrementAndGet()
                }
            }
        }.awaitAll()
        assertEquals(1, most.get())
    }
}
