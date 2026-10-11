package com.memoryvault.app.ml.model

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Whether this phone can run the on-device language model. Loading a 3 GB model on a phone
 * without enough memory, or without a 64-bit CPU, kills the app from native code with no way to
 * recover, so the check happens before download and before load. Search works either way.
 */
object DeviceSupport {

    enum class Result { OK, TOO_LITTLE_MEMORY, UNSUPPORTED_CPU }

    /** A phone sold as "6 GB" reports about 5.5 GB; "4 GB" phones report under 4 GB. */
    const val MIN_RAM_BYTES = 4_500_000_000L

    private val SUPPORTED_ABIS = setOf("arm64-v8a", "x86_64")

    fun evaluate(totalRamBytes: Long, abis: Array<String>): Result = when {
        abis.none { it in SUPPORTED_ABIS } -> Result.UNSUPPORTED_CPU
        totalRamBytes < MIN_RAM_BYTES -> Result.TOO_LITTLE_MEMORY
        else -> Result.OK
    }

    fun evaluate(context: Context): Result {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return evaluate(info.totalMem, Build.SUPPORTED_ABIS)
    }

    fun message(result: Result): String? = when (result) {
        Result.OK -> null
        Result.TOO_LITTLE_MEMORY ->
            "This phone doesn't have enough memory for the on-device AI. Search still works."
        Result.UNSUPPORTED_CPU ->
            "This phone's processor isn't supported by the on-device AI. Search still works."
    }
}
