package com.memoryvault.app.ml.storage

import androidx.work.OneTimeWorkRequestBuilder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExpeditedWorkTest {

    @Test
    fun `android 10 and 11 get ordinary work, which needs no notification`() {
        listOf(29, 30).forEach { sdk ->
            val request = OneTimeWorkRequestBuilder<FileProcessingWorker>().expeditedIfSupported(sdk).build()
            assertFalse("sdk $sdk", request.workSpec.expedited)
        }
    }

    @Test
    fun `android 12 and later get expedited work`() {
        listOf(31, 34, 36).forEach { sdk ->
            val request = OneTimeWorkRequestBuilder<FileProcessingWorker>().expeditedIfSupported(sdk).build()
            assertTrue("sdk $sdk", request.workSpec.expedited)
        }
    }
}
