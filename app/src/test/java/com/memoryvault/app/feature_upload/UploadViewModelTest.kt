package com.memoryvault.app.feature_upload

import android.content.Context
import android.net.Uri
import androidx.work.WorkManager
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.MemoryRepository
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UploadViewModelTest {

    private val context = mockk<Context>(relaxed = true)
    private val storage = mockk<FileStorageRepository>(relaxed = true)
    private val repository = mockk<MemoryRepository>(relaxed = true)
    private val viewModel = UploadViewModel(context, storage, repository, mockk<WorkManager>(relaxed = true))

    @After
    fun reset() {
        DatabaseSafety.runningOnRecovery = false
    }

    @Test
    fun `adding is refused while the app runs on the recovery database`() {
        DatabaseSafety.runningOnRecovery = true

        viewModel.uploadFile(mockk<Uri>(), "bill.pdf", "application/pdf")

        assertEquals(UserMessage.RECOVERY_MODE_READ_ONLY, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isUploading)
        // Nothing was copied into the vault and nothing was saved.
        coVerify(exactly = 0) { storage.copyUriToInternal(any(), any()) }
        coVerify(exactly = 0) { repository.insertMemory(any()) }
    }
}
