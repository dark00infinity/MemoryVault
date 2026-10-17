package com.memoryvault.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {

    private var now = 1_000_000L
    private val lock = AppLock(graceMillis = 30_000, clock = { now })

    @Test
    fun `starts locked`() {
        assertFalse(lock.unlocked.value)
    }

    @Test
    fun `stays open for a short absence`() {
        lock.unlock()
        lock.onLeftApp()
        now += 10_000
        lock.onReturned()
        assertTrue(lock.unlocked.value)
    }

    @Test
    fun `locks again after a long absence`() {
        lock.unlock()
        lock.onLeftApp()
        now += 30_000
        lock.onReturned()
        assertFalse(lock.unlocked.value)
    }

    @Test
    fun `turning the phone does not lock`() {
        lock.unlock()
        lock.onLeftApp()
        now += 200
        lock.onReturned()
        assertTrue(lock.unlocked.value)
    }

    @Test
    fun `the absence is measured from the first time it left, not the latest stop`() {
        lock.unlock()
        lock.onLeftApp()
        now += 20_000
        lock.onLeftApp() // a second stop signal without a return in between
        now += 20_000
        lock.onReturned()
        assertFalse(lock.unlocked.value)
    }

    @Test
    fun `returning without having left changes nothing`() {
        lock.unlock()
        now += 999_999
        lock.onReturned()
        assertTrue(lock.unlocked.value)
    }

    @Test
    fun `after locking, a new check opens it and a new absence is timed afresh`() {
        lock.unlock()
        lock.onLeftApp()
        now += 60_000
        lock.onReturned()
        assertFalse(lock.unlocked.value)
        lock.unlock()
        lock.onLeftApp()
        now += 5_000
        lock.onReturned()
        assertTrue(lock.unlocked.value)
    }

    @Test
    fun `locking by hand takes effect at once`() {
        lock.unlock()
        lock.lock()
        assertFalse(lock.unlocked.value)
    }
}
