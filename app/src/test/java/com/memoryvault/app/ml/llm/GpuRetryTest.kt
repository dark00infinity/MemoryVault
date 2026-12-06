package com.memoryvault.app.ml.llm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GpuRetryTest {

    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_800_000_000_000L
    private val none = GpuRetry.NONE

    @Test
    fun `a phone where the GPU never failed tries it`() {
        assertTrue(GpuRetry.shouldTry(none, 0L, none, currentVersion = 5, now = now))
    }

    @Test
    fun `a clean failure waits a week on the same version`() {
        assertFalse(GpuRetry.shouldTry(none, now - 2 * day, 5, currentVersion = 5, now = now))
        assertTrue(GpuRetry.shouldTry(none, now - 8 * day, 5, currentVersion = 5, now = now))
    }

    @Test
    fun `a clean failure gets one attempt in a new session`() {
        assertTrue(GpuRetry.shouldTry(none, now - day, 5, 5, now, firstAttemptThisSession = true))
        assertFalse(GpuRetry.shouldTry(none, now - day, 5, 5, now, firstAttemptThisSession = false))
    }

    @Test
    fun `a new session does not retry a GPU that crashed this version`() {
        assertFalse(GpuRetry.shouldTry(5, 0L, none, 5, now, firstAttemptThisSession = true))
    }

    @Test
    fun `a new app version tries again at once`() {
        assertTrue(GpuRetry.shouldTry(none, now - day, 5, currentVersion = 6, now = now))
        assertTrue(GpuRetry.shouldTry(5, 0L, none, currentVersion = 6, now = now))
    }

    @Test
    fun `a crash is not retried on the version that crashed, however long ago`() {
        assertFalse(GpuRetry.shouldTry(5, 0L, none, currentVersion = 5, now = now))
    }

    @Test
    fun `a clock that went backwards does not block the GPU for ever`() {
        assertTrue(GpuRetry.shouldTry(none, now + 30 * day, 5, currentVersion = 5, now = now))
    }

    @Test
    fun `one interrupted GPU start is not held against the GPU`() {
        assertFalse(GpuRetry.givesUpAfter(1))
        assertTrue(GpuRetry.givesUpAfter(2))
    }
}
