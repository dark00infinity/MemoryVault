package com.memoryvault.app.ml.model

import com.memoryvault.app.core.common.error.UserMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
