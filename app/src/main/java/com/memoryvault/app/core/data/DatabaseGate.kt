package com.memoryvault.app.core.data

import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import dagger.Lazy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Opens the database away from the main thread. Building it asks the Keystore for the key, and after an update copies
 * and upgrades the file, which takes long enough on a large vault for Android to report the app as not responding.
 * Anything on the main thread that leads to the database (a screen's view model, an activity's injected field) waits for
 * [open], or for [ready], first. Background workers are built off the main thread and need no wait.
 */
@Singleton
class DatabaseGate internal constructor(
    private val database: Lazy<MemoryVaultDatabase>,
    private val dispatcher: CoroutineDispatcher,
) {
    @Inject
    constructor(database: Lazy<MemoryVaultDatabase>) : this(database, Dispatchers.IO)

    private val _ready = MutableStateFlow(false)

    /** True once the database has been opened. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    /** Returns when the database is open. Safe to call from anywhere, and more than once: it is opened only once. */
    suspend fun open() {
        if (_ready.value) return
        withContext(dispatcher) { database.get() }
        _ready.value = true
    }
}
