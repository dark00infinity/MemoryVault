package com.memoryvault.app.ml.model

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.memoryvault.app.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Downloads the language model (about 2.6 GB) as foreground work with a progress notification, so it keeps going when
 * the person leaves the app, and resumes after the process is stopped. [AiModelManager] does the work; this only gives
 * it a life of its own.
 */
@HiltWorker
class AiModelDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val manager: AiModelManager,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        runCatching { setForeground(foregroundInfo(0)) }
        var shown = 0
        val ok = manager.runDownload { progress ->
            // A notification per percent is plenty.
            if (progress != shown) {
                shown = progress
                runCatching { setForegroundAsync(foregroundInfo(progress)) }
            }
        }
        return when {
            ok -> Result.success()
            // The network went away: WorkManager starts this again when it is back, and the download resumes.
            manager.waitingForNetwork() && runAttemptCount < MAX_ATTEMPTS -> Result.retry()
            else -> Result.failure()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(0)

    private fun foregroundInfo(progress: Int): ForegroundInfo {
        val context = applicationContext
        val notifications = context.getSystemService(NotificationManager::class.java)
        if (notifications.getNotificationChannel(CHANNEL) == null) {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.notification_channel_downloads), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.notification_ai_download_title))
            .setContentText(context.getString(R.string.ai_downloading, progress))
            .setProgress(100, progress, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val NAME = "ai_model_download"
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 4101
        private const val MAX_ATTEMPTS = 50

        /** [replace]: the running request gives way, because the network it may use has changed. */
        fun enqueue(workManager: WorkManager, allowMobileData: Boolean = false, replace: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<AiModelDownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(DownloadNetwork.networkType(allowMobileData))
                        .setRequiresStorageNotLow(true)
                        .build(),
                )
                .build()
            workManager.enqueueUniqueWork(NAME, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
        }

        fun cancel(workManager: WorkManager) {
            workManager.cancelUniqueWork(NAME)
        }
    }
}
