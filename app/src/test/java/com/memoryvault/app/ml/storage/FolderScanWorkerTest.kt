package com.memoryvault.app.ml.storage

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.WorkerParameters
import com.memoryvault.app.core.domain.model.IndexedFolder
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.IndexedFolderRepository
import com.memoryvault.app.core.domain.repository.MemoryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

/** A file of a watched folder that could not be taken is taken by a later scan. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FolderScanWorkerTest {

    /** A documents provider that lists one picture, or does not answer. */
    class FakeDocuments : ContentProvider() {
        var answers = true
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? {
            if (!answers) return null
            return MatrixCursor(projection!!).apply {
                addRow(arrayOf<Any>("photo", "photo.png", "image/png", 1_000L, 100L))
            }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    private val context: Context = RuntimeEnvironment.getApplication()
    private val tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "folder").toString()
    private val folders = mockk<IndexedFolderRepository>(relaxed = true)
    private val memories = mockk<MemoryRepository>(relaxed = true)
    private val files = mockk<FileStorageRepository>(relaxed = true)
    private lateinit var provider: FakeDocuments
    private var cutoff = 0L

    @Before
    fun setUp() {
        provider = Robolectric.buildContentProvider(FakeDocuments::class.java).create(AUTHORITY).get()
        context.getSharedPreferences(FolderScanWorker.RETRY_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        coEvery { folders.getFoldersOnce() } answers { listOf(IndexedFolder(uri = tree, displayName = "folder", lastScanDate = cutoff)) }
        coEvery { folders.markScanned(any(), any()) } answers { cutoff = secondArg() }
        coEvery { memories.getMemoryBySourceUri(any()) } returns null
    }

    private suspend fun scan() = FolderScanWorker(context, mockk<WorkerParameters>(relaxed = true), folders, memories, files, mockk(relaxed = true)).doWork()

    private fun retries() = context.getSharedPreferences(FolderScanWorker.RETRY_PREFS, Context.MODE_PRIVATE).getStringSet(tree, emptySet())

    @Test
    fun `a file whose copy failed is copied by the next scan, then left alone`() = runTest {
        coEvery { files.copyUriToInternal(any(), any()) } throws IOException("busy") andThen "/stored/photo"

        scan()
        assertEquals(setOf("photo"), retries())

        scan()
        assertEquals(emptySet<String>(), retries())
        coVerify(exactly = 1) { memories.insertMemory(any()) }

        scan()
        coVerify(exactly = 2) { files.copyUriToInternal(any(), any()) }
    }

    @Test
    fun `nothing is added while the app runs on its recovery database`() = runTest {
        com.memoryvault.app.core.data.room.DatabaseSafety.runningOnRecovery = true
        try {
            scan()
        } finally {
            com.memoryvault.app.core.data.room.DatabaseSafety.runningOnRecovery = false
        }
        coVerify(exactly = 0) { files.copyUriToInternal(any(), any()) }
    }

    @Test
    fun `a folder that does not answer keeps its cutoff`() = runTest {
        provider.answers = false

        scan()

        coVerify(exactly = 0) { folders.markScanned(any(), any()) }
    }

    @Test
    fun `the stored copy is removed when the item cannot be saved`() = runTest {
        coEvery { files.copyUriToInternal(any(), any()) } returns "/stored/photo"
        coEvery { memories.insertMemory(any()) } throws IllegalStateException("full")

        scan()

        coVerify { files.deleteFile("/stored/photo") }
        assertEquals(setOf("photo"), retries())
    }

    private companion object {
        const val AUTHORITY = "com.example.documents"
    }
}
