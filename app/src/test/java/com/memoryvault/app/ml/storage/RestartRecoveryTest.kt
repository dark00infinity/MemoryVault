package com.memoryvault.app.ml.storage

import android.content.Context
import android.provider.Settings
import androidx.room.Room
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.data.room.MemoryEntity
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RestartRecoveryTest {

    private lateinit var context: Context
    private lateinit var db: MemoryVaultDatabase
    private lateinit var recovery: RestartRecovery

    private fun boots(count: Int) = Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, count)

    private suspend fun item(id: String, status: String) = db.memoryDao().insertMemory(
        MemoryEntity(
            id = id, filename = id, title = id, uploadDate = 0, modifiedDate = 0, mimeType = "text/plain", size = 1, tags = "",
            userNote = "", ocrText = "", extractedText = "", chunkIds = "", localPath = "", status = status, type = "TEXT", errorMessage = "",
        ),
    )

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, MemoryVaultDatabase::class.java).allowMainThreadQueries().build()
        recovery = RestartRecovery(context, db)
        DatabaseSafety.clearFailure(context)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `checks the database once per restart`() = runTest {
        boots(5)
        assertNotNull(recovery.run("model") { })
        assertNull("same boot: no second check", recovery.run("model") { })
        boots(6)
        assertNotNull(recovery.run("model") { })
    }

    @Test
    fun `hands back unfinished items on every start and leaves finished ones`() = runTest {
        boots(1)
        item("unfinished", "PROCESSING")
        item("finished", "READY")
        item("failed", "ERROR")
        repeat(2) {
            val handed = ArrayList<String>()
            recovery.run("model") { handed.add(it) }
            assertEquals(listOf("unfinished"), handed)
        }
    }

    @Test
    fun `a sound database shows no problem`() = runTest {
        boots(1)
        item("one", "READY")
        val report = recovery.run("model") { }!!
        assertTrue(report.toString(), report.sound)
        assertFalse(report.damaged)
        assertNull(DatabaseSafety.lastFailure(context))
    }
}
