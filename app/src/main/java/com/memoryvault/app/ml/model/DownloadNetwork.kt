package com.memoryvault.app.ml.model

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.NetworkType

/**
 * Which network the big model download may use. The answer model is about 2.5 GB, so by default it waits for an unmetered
 * connection (Wi-Fi); the person can allow mobile data in Settings. The choice applies to downloads started afterwards.
 */
object DownloadNetwork {
    private const val PREFS = "download_options"
    private const val KEY_MOBILE = "allow_mobile_data"

    fun allowsMobileData(context: Context): Boolean =
        runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_MOBILE, false) }.getOrDefault(false)

    fun setAllowsMobileData(context: Context, allow: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_MOBILE, allow).apply()
    }

    fun networkType(allowMobile: Boolean): NetworkType = if (allowMobile) NetworkType.CONNECTED else NetworkType.UNMETERED

    /** Whether a download allowed to use [allowMobile] networks could run right now. */
    fun available(context: Context, allowMobile: Boolean): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        return allowMobile || capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
