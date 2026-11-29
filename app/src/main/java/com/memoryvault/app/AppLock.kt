package com.memoryvault.app

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the vault is currently open, for the fingerprint/face lock.
 *
 * The vault opens with a successful check and closes again when the app has been out of sight for
 * [graceMillis]. A short grace period lets the person pick a file in the system's file picker or
 * glance at a notification without being asked again; a longer absence, or the app being closed
 * by the system, requires the check anew. The state lives in a view model, so turning the phone
 * does not lock it, and not in saved instance state, so it is never restored as "open" in a new process.
 */
class AppLock(
    private val graceMillis: Long = GRACE_MILLIS,
    // Time since the phone started, sleep included: changing the date or time of the phone does not move it.
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()

    private var leftAt: Long? = null

    fun unlock() {
        _unlocked.value = true
        leftAt = null
    }

    fun lock() {
        _unlocked.value = false
        leftAt = null
    }

    /** The app is no longer on screen. */
    fun onLeftApp() {
        if (leftAt == null) leftAt = clock()
    }

    /** The app is on screen again; closes the vault if it was away for longer than the grace period. */
    fun onReturned() {
        val left = leftAt ?: return
        leftAt = null
        if (clock() - left >= graceMillis) _unlocked.value = false
    }

    companion object {
        const val GRACE_MILLIS = 30_000L
    }
}
