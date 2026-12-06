package com.memoryvault.app.core.data

import android.content.Context
import android.net.Uri
import com.memoryvault.app.core.data.backup.BackupCodec
import com.memoryvault.app.core.data.backup.BackupException
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.data.backup.VaultBackup
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.MemoryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class VaultBackupTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val memories = mockk<MemoryRepository>()
    private val storage = mockk<FileStorageRepository>()

    private fun item(id: String): MemoryItem {
        val stored = File(context.filesDir, id).apply { writeText("sealed") }
        return MemoryItem(id = id, filename = "$id.txt", title = id, mimeType = "text/plain", size = 1, localPath = stored.path)
    }

    /** A backup holding the items "first" and "second", and a store that takes imported files. */
    private suspend fun backup(passphrase: String): Uri {
        every { memories.getAllMemories() } returns flowOf(listOf(item("first"), item("second")))
        coEvery { storage.readFile(any()) } answers { File(firstArg<String>()).name.toByteArray() }
        coEvery { storage.copyUriToInternal(any(), any()) } answers { "/stored/" + secondArg<String>() }
        coEvery { memories.insertMemory(any()) } answers { firstArg<MemoryItem>().id }
        val destination = Uri.fromFile(File(context.cacheDir, "round.mvbackup"))
        vault().export(destination, passphrase.toCharArray(), iterations = 1_000)
        return destination
    }

    private fun vault() = VaultBackup(context, memories, storage, mockk(relaxed = true))

    private fun importLeftovers() = context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("import_") }

    @Test
    fun `an import adds the items that are not here and leaves the others`() = runTest {
        val source = backup("a long passphrase")
        coEvery { memories.getMemoryById("first") } returns item("first")
        coEvery { memories.getMemoryById("second") } returns null

        val result = vault().import(source, "a long passphrase".toCharArray())

        assertEquals(VaultBackup.Imported(added = 1, alreadyThere = 1), result)
        coVerify(exactly = 1) { memories.insertMemory(match { it.id == "second" && it.status == MemoryStatus.PROCESSING && it.localPath == "/stored/second.txt" }) }
        assertEquals(emptyList<File>(), importLeftovers())
    }

    @Test
    fun `a wrong passphrase adds nothing`() = runTest {
        val source = backup("a long passphrase")

        val failure = runCatching { vault().import(source, "another passphrase".toCharArray()) }.exceptionOrNull()

        assertEquals(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, (failure as? BackupException)?.reason)
        coVerify(exactly = 0) { memories.insertMemory(any()) }
    }

    @Test
    fun `a failed import leaves no plaintext file behind`() = runTest {
        val source = backup("a long passphrase")
        coEvery { memories.getMemoryById(any()) } returns null
        coEvery { storage.copyUriToInternal(any(), any()) } throws IOException("full")

        val failure = runCatching { vault().import(source, "a long passphrase".toCharArray()) }.exceptionOrNull()

        assertTrue(failure != null)
        assertEquals(emptyList<File>(), importLeftovers())
    }

    @Test
    fun `an import that cannot save the database row removes the copied file`() = runTest {
        val source = backup("a long passphrase")
        coEvery { memories.getMemoryById(any()) } returns null
        coEvery { memories.insertMemory(any()) } throws IOException("database full")
        coEvery { storage.deleteFile(any()) } returns Unit

        assertTrue(runCatching { vault().import(source, "a long passphrase".toCharArray()) }.isFailure)

        coVerify(exactly = 1) { storage.deleteFile("/stored/first.txt") }
        assertEquals(emptyList<File>(), importLeftovers())
    }

    @Test
    fun `nothing is imported while the app runs on its recovery database`() = runTest {
        val source = backup("a long passphrase")
        DatabaseSafety.runningOnRecovery = true
        try {
            assertTrue(runCatching { vault().import(source, "a long passphrase".toCharArray()) }.isFailure)
        } finally {
            DatabaseSafety.runningOnRecovery = false
        }
        coVerify(exactly = 0) { memories.insertMemory(any()) }
    }

    @Test
    fun `a file that cannot be read is left out and the others are exported`() = runTest {
        val items = listOf(item("first"), item("broken"), item("last"))
        every { memories.getAllMemories() } returns flowOf(items)
        coEvery { storage.readFile(any()) } answers {
            val path = firstArg<String>()
            if (path.endsWith("broken")) throw IOException("cannot decrypt")
            File(path).name.toByteArray()
        }
        val destination = File(context.cacheDir, "vault.mvbackup")
        val passphrase = "a long passphrase"

        val result = VaultBackup(context, memories, storage, mockk(relaxed = true))
            .export(Uri.fromFile(destination), passphrase.toCharArray(), iterations = 1_000)

        assertEquals(VaultBackup.Exported(items = 2, skipped = 1), result)
        val read = ArrayList<String>()
        destination.inputStream().use { input -> BackupCodec.read(input, passphrase.toCharArray()) { read.add(it.id) } }
        assertEquals(listOf("first", "last"), read)
    }
}
