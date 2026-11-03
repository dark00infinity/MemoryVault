package com.memoryvault.app.ml.model

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.memoryvault.app.core.common.error.UserMessage

/**
 * Whether this phone can run the on-device language model. Loading a 3 GB model on a phone
 * without enough memory, or without a 64-bit CPU, kills the app from native code with no way to
 * recover, so the check happens before download and before load. Search works either way.
 */
object DeviceSupport {

    enum class Result { OK, TOO_LITTLE_MEMORY, UNSUPPORTED_CPU }

    /** A phone sold as "6 GB" reports about 5.5 GB; "4 GB" phones report under 4 GB. */
    const val MIN_RAM_BYTES = 4_500_000_000L

    /** A phone sold as "8 GB" reports about 7.4 GB; "6 GB" phones report about 5.5 GB, so this separates them. */
    const val WARM_RAM_BYTES = 7_000_000_000L

    /**
     * How the answer model is used on a phone. Below 4.5 GB only search runs. From 4.5 GB the model loads when a question
     * is asked and is freed after a while and when the system runs short of memory. From 7 GB it is loaded while the person
     * is still typing and kept.
     */
    enum class Tier { SEARCH_ONLY, ON_DEMAND, WARM }

    private val SUPPORTED_ABIS = setOf("arm64-v8a", "x86_64")

    fun tier(totalRamBytes: Long, abis: Array<String>): Tier = when {
        evaluate(totalRamBytes, abis) != Result.OK -> Tier.SEARCH_ONLY
        totalRamBytes >= WARM_RAM_BYTES -> Tier.WARM
        else -> Tier.ON_DEMAND
    }

    fun tier(context: Context): Tier {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return tier(info.totalMem, Build.SUPPORTED_ABIS)
    }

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

    fun errorFor(result: Result): UserMessage? = when (result) {
        Result.OK -> null
        Result.TOO_LITTLE_MEMORY -> UserMessage.DEVICE_LOW_MEMORY
        Result.UNSUPPORTED_CPU -> UserMessage.DEVICE_UNSUPPORTED_CPU
    }
}
