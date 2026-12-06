package com.memoryvault.app.ml.storage

import android.content.Context

/**
 * Counts, on disk, the runs of an item's processing that began and have not ended. A run that fails or is cancelled
 * ends; one that takes the process with it (a native crash, the system killing the app for memory) does not, and its
 * count is all that is left of it.
 */
class ProcessingAttempts(context: Context) {

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    /** Records that a run begins, on disk before it returns. Returns the number of this run among those not ended. */
    fun begin(memoryId: String): Int {
        val run = prefs.getInt(memoryId, 0) + 1
        prefs.edit().putInt(memoryId, run).commit()
        return run
    }

    fun end(memoryId: String) {
        prefs.edit().remove(memoryId).apply()
    }

    companion object {
        private const val PREFS = "processing_attempts"

        /** Unfinished runs allowed: a phone that restarts or an app closed at a bad moment must not cost an item. */
        const val MAX_UNFINISHED = 3
    }
}
