package com.memoryvault.app.ml.storage

import android.os.Build
import androidx.work.OneTimeWorkRequest
import androidx.work.OutOfQuotaPolicy

/**
 * Asks the system to run a job promptly rather than deferring it. Before Android 12 an expedited
 * job runs as a foreground service and the worker must supply a notification for it; these workers
 * do not, so on Android 10 and 11 the request would fail. There they run as ordinary work, which
 * starts right away anyway when the phone is not idle.
 */
internal fun OneTimeWorkRequest.Builder.expeditedIfSupported(sdk: Int = Build.VERSION.SDK_INT): OneTimeWorkRequest.Builder =
    if (sdk >= Build.VERSION_CODES.S) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) else this
