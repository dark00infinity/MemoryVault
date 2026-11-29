package com.memoryvault.app

import android.os.SystemClock
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** The lock measures the time away with the phone's running time, which setting the clock back cannot shorten. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AppLockClockTest {

    @Test
    fun `the lock closes when the phone has run for longer than the grace period`() {
        val lock = AppLock()
        lock.unlock()
        val left = SystemClock.elapsedRealtime()
        lock.onLeftApp()

        // Moves the running time only; the date and time stay where they were.
        ShadowSystemClock.advanceBy(Duration.ofMillis(AppLock.GRACE_MILLIS + 1_000))
        check(SystemClock.elapsedRealtime() - left > AppLock.GRACE_MILLIS)
        lock.onReturned()

        assertFalse(lock.unlocked.value)
    }
}
