package com.memoryvault.app.ml.model

import android.content.Context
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
}
