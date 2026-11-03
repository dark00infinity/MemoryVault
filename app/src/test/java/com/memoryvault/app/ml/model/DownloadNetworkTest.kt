package com.memoryvault.app.ml.model

import org.robolectric.RuntimeEnvironment
import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DownloadNetworkTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun `the model waits for Wi-Fi unless mobile data is allowed`() {
        assertEquals(NetworkType.UNMETERED, DownloadNetwork.networkType(allowMobile = false))
        assertEquals(NetworkType.CONNECTED, DownloadNetwork.networkType(allowMobile = true))
    }

    @Test
    fun `mobile data is off by default and the choice is remembered`() {
        assertFalse(DownloadNetwork.allowsMobileData(context))
        DownloadNetwork.setAllowsMobileData(context, true)
        assertTrue(DownloadNetwork.allowsMobileData(context))
        DownloadNetwork.setAllowsMobileData(context, false)
        assertFalse(DownloadNetwork.allowsMobileData(context))
    }
}
