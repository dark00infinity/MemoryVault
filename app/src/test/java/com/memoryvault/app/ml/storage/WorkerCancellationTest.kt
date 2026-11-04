package com.memoryvault.app.ml.storage

import android.content.Context
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A worker that is stopped (a REPLACE re-enqueue, or the system) must stay stopped, not report a failure to retry. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WorkerCancellationTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val service = mockk<FileProcessingService>()

    private fun params(attempt: Int = 0): WorkerParameters = mockk(relaxed = true) {
        every { inputData } returns Data.Builder().putString(FileProcessingWorker.KEY_MEMORY_ID, "m1").build()
        every { runAttemptCount } returns attempt
    }

    @Test
    fun `file processing rethrows cancellation`() = runTest {
        coEvery { service.processFile(any()) } throws CancellationException("replaced")
        try {
            FileProcessingWorker(context, params(), service).doWork()
            fail("the cancellation must not be turned into a result")
        } catch (e: CancellationException) {
            assertEquals("replaced", e.message)
        }
    }

    @Test
    fun `reindex rethrows cancellation`() = runTest {
        coEvery { service.reindexIfNeeded() } throws CancellationException("replaced")
        try {
            ReindexWorker(context, params(), service, io.mockk.mockk(relaxed = true)).doWork()
            fail("the cancellation must not be turned into a result")
        } catch (e: CancellationException) {
            assertEquals("replaced", e.message)
        }
    }

    @Test
    fun `an ordinary failure is still retried a few times and then given up on`() = runTest {
        coEvery { service.processFile(any()) } throws IllegalStateException("boom")
        assertEquals(ListenableWorker.Result.retry(), FileProcessingWorker(context, params(attempt = 0), service).doWork())
        assertTrue(FileProcessingWorker(context, params(attempt = 3), service).doWork() is ListenableWorker.Result.Failure)
    }
}
