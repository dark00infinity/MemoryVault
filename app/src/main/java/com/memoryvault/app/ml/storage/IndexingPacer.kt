package com.memoryvault.app.ml.storage

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps background indexing gentle on the phone: one item at a time, and a short rest after every [batch] items. Without it
 * WorkManager runs several items at once, all reading text and embedding on the CPU, and a large import keeps the phone at
 * full load for as long as it lasts. A Galaxy S24 on its first firmware froze and restarted under that load.
 *
 * The rest comes after an item is finished, so a person saving one thing never waits for it.
 */
@Singleton
class IndexingPacer(
    private val batch: Int = BATCH,
    private val pauseMillis: Long = PAUSE_MILLIS,
) {
    @Inject
    constructor() : this(BATCH, PAUSE_MILLIS)

    private val turn = Mutex()
    private var sinceRest = 0

    /** Runs [block] when no other indexing work is running; [items] says how many items it counts for. */
    suspend fun <T> paced(items: Int = 1, block: suspend () -> T): T = turn.withLock {
        val result = block()
        sinceRest += items
        if (sinceRest >= batch) {
            sinceRest = 0
            delay(pauseMillis)
        }
        result
    }

    companion object {
        const val BATCH = 10
        const val PAUSE_MILLIS = 2_000L
    }
}
