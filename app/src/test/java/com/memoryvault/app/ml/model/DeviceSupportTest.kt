package com.memoryvault.app.ml.model

import com.memoryvault.app.core.common.error.UserMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSupportTest {

    private val sixGbPhone = 5_700_000_000L
    private val fourGbPhone = 3_800_000_000L

    @Test
    fun `a modern arm phone with enough memory is supported`() {
        assertEquals(DeviceSupport.Result.OK, DeviceSupport.evaluate(sixGbPhone, arrayOf("arm64-v8a", "armeabi-v7a", "armeabi")))
    }

    @Test
    fun `a 4 GB phone is not supported`() {
        assertEquals(DeviceSupport.Result.TOO_LITTLE_MEMORY, DeviceSupport.evaluate(fourGbPhone, arrayOf("arm64-v8a")))
    }

    @Test
    fun `a 32 bit only phone is not supported whatever its memory`() {
        assertEquals(DeviceSupport.Result.UNSUPPORTED_CPU, DeviceSupport.evaluate(8_000_000_000L, arrayOf("armeabi-v7a", "armeabi")))
    }

    @Test
    fun `cpu is checked before memory`() {
        assertEquals(DeviceSupport.Result.UNSUPPORTED_CPU, DeviceSupport.evaluate(1_000_000_000L, arrayOf("armeabi-v7a")))
    }

    @Test
    fun `the x86_64 emulator is supported`() {
        assertEquals(DeviceSupport.Result.OK, DeviceSupport.evaluate(sixGbPhone, arrayOf("x86_64", "x86")))
    }

    @Test
    fun `an empty abi list is not supported`() {
        assertEquals(DeviceSupport.Result.UNSUPPORTED_CPU, DeviceSupport.evaluate(sixGbPhone, emptyArray()))
    }

    @Test
    fun `the memory limit is inclusive`() {
        assertEquals(DeviceSupport.Result.OK, DeviceSupport.evaluate(DeviceSupport.MIN_RAM_BYTES, arrayOf("arm64-v8a")))
        assertEquals(
            DeviceSupport.Result.TOO_LITTLE_MEMORY,
            DeviceSupport.evaluate(DeviceSupport.MIN_RAM_BYTES - 1, arrayOf("arm64-v8a")),
        )
    }

    @Test
    fun `zero or negative memory is not supported`() {
        assertEquals(DeviceSupport.Result.TOO_LITTLE_MEMORY, DeviceSupport.evaluate(0, arrayOf("arm64-v8a")))
        assertEquals(DeviceSupport.Result.TOO_LITTLE_MEMORY, DeviceSupport.evaluate(-1, arrayOf("arm64-v8a")))
    }

    @Test
    fun `every unsupported result maps to its own message`() {
        assertNull(DeviceSupport.errorFor(DeviceSupport.Result.OK))
        assertEquals(UserMessage.DEVICE_LOW_MEMORY, DeviceSupport.errorFor(DeviceSupport.Result.TOO_LITTLE_MEMORY))
        assertEquals(UserMessage.DEVICE_UNSUPPORTED_CPU, DeviceSupport.errorFor(DeviceSupport.Result.UNSUPPORTED_CPU))
    }

    // ---- how the model is used ----

    @Test
    fun `a 4 GB phone only searches`() {
        assertEquals(DeviceSupport.Tier.SEARCH_ONLY, DeviceSupport.tier(fourGbPhone, arrayOf("arm64-v8a")))
    }

    @Test
    fun `a 6 GB phone loads the model when a question is asked`() {
        assertEquals(DeviceSupport.Tier.ON_DEMAND, DeviceSupport.tier(sixGbPhone, arrayOf("arm64-v8a")))
    }

    @Test
    fun `an 8 GB phone keeps the model warm`() {
        assertEquals(DeviceSupport.Tier.WARM, DeviceSupport.tier(7_400_000_000L, arrayOf("arm64-v8a")))
    }

    @Test
    fun `a 32 bit phone only searches whatever its memory`() {
        assertEquals(DeviceSupport.Tier.SEARCH_ONLY, DeviceSupport.tier(12_000_000_000L, arrayOf("armeabi-v7a")))
    }

    @Test
    fun `the tier boundaries are where the phones' reported memory falls`() {
        assertEquals(DeviceSupport.Tier.ON_DEMAND, DeviceSupport.tier(DeviceSupport.MIN_RAM_BYTES, arrayOf("arm64-v8a")))
        assertEquals(DeviceSupport.Tier.ON_DEMAND, DeviceSupport.tier(DeviceSupport.WARM_RAM_BYTES - 1, arrayOf("arm64-v8a")))
        assertEquals(DeviceSupport.Tier.WARM, DeviceSupport.tier(DeviceSupport.WARM_RAM_BYTES, arrayOf("arm64-v8a")))
    }

    @Test
    fun `isSlowMaliGpu flags legacy Mali and pre-Xclipse Exynos chips only`() {
        assertTrue(DeviceSupport.isSlowMaliGpu(hardware = "exynos2100", board = "exynos2100", socModel = "", model = "SM-G991B"))
        assertTrue(DeviceSupport.isSlowMaliGpu(hardware = "mt6893", board = "mali", socModel = "MT6893", model = "Phone"))
        assertFalse(DeviceSupport.isSlowMaliGpu(hardware = "qcom", board = "pineapple", socModel = "SM8650", model = "SM-S921B"))
        assertFalse(DeviceSupport.isSlowMaliGpu(hardware = "exynos", board = "s5e9945", socModel = "s5e9945", model = "SM-S921B"))
        assertFalse(DeviceSupport.isSlowMaliGpu(hardware = "exynos", board = "exynos9945", socModel = "Xclipse 940", model = "SM-S921B"))
        assertTrue(DeviceSupport.isSlowMaliGpu(hardware = "exynos", board = "exynos2200", socModel = "Tensor G3", model = "Pixel 8"))
        assertFalse(DeviceSupport.isSlowMaliGpu(hardware = "exynos", board = "exynos", socModel = "Tensor G4", model = "Pixel 9"))
    }
}
