package com.memoryvault.app.core.data

import android.content.Context
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.domain.repository.MemoryRepository
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class VaultEraserTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val repository = mockk<MemoryRepository>(relaxed = true)
    private val reports = mockk<AnswerReports>(relaxed = true)
    private val eraser = VaultEraser(context, repository, reports)

    private fun database(name: String) = File(context.getDatabasePath("memoryvault.db").parentFile, name)

    private fun make(file: File) = file.apply {
        parentFile!!.mkdirs()
        writeText("personal")
    }

    private fun copies() = listOf(
        make(database("pre-migration/memoryvault.db")),
        make(database("pre-rekey/memoryvault.db")),
        make(database("memoryvault.db.corrupt-1")),
        make(database("memoryvault.db-wal.corrupt-1")),
        make(database("memoryvault.db.plaintext")),
        make(database("memoryvault-recovery.db")),
        make(File(context.filesDir, "stored_files/orphan")),
        make(File(context.filesDir, "last_crash.log")),
        make(File(context.cacheDir, "shared_1.txt")),
        make(File(context.cacheDir, "import_1.tmp")),
    )

    @Before
    @After
    fun reset() {
        DatabaseSafety.runningOnRecovery = false
    }

    @Test
    fun `the items, the reports and every copy are removed, and the live database is left`() = runTest {
        val live = listOf(make(database("memoryvault.db")), make(database("memoryvault.db-wal")))
        val model = make(File(context.filesDir, "models/model.litertlm"))
        val copies = copies()

        eraser.eraseAll()

        coVerify { repository.deleteAllMemories() }
        coVerify { reports.clear() }
        assertEquals(emptyList<String>(), copies.filter { it.exists() }.map { it.name })
        assertEquals(live + model, (live + model).filter { it.exists() })
    }

    @Test
    fun `on the recovery database the files that could bring the items back are kept`() = runTest {
        val copies = copies()
        DatabaseSafety.runningOnRecovery = true

        eraser.eraseAll()

        coVerify { repository.deleteAllMemories() }
        assertEquals(copies, copies.filter { it.exists() })
    }
}
