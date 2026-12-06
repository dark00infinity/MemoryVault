package com.memoryvault.app.core.common.util

import android.content.Context
import android.content.Intent
import android.os.Process

/** Starts the app again from its first screen, in a new process (the database is opened once per process). */
object AppRestart {
    fun now(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        Process.killProcess(Process.myPid())
    }
}
