package com.memoryvault.app.core.data

import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import dagger.Lazy
import io.mockk.mockk
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

class DatabaseGateTest {

    @Test
    fun `the database is built once, on another thread, and only when asked`() {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "database") }
        try {
            val builtOn = ArrayList<String>()
            val database = mockk<MemoryVaultDatabase>()
            val gate = DatabaseGate(
                Lazy {
                    builtOn.add(Thread.currentThread().name)
                    database
                },
                executor.asCoroutineDispatcher(),
            )
            assertFalse(gate.ready.value)
            assertEquals(emptyList<String>(), builtOn)

            runBlocking {
                gate.open()
                gate.open()
            }

            assertTrue(gate.ready.value)
            assertEquals(1, builtOn.size)
            assertTrue(builtOn.single(), builtOn.single().startsWith("database"))
        } finally {
            executor.shutdown()
        }
    }
}
