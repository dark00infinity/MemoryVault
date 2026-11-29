package com.memoryvault.app.ml.storage

import android.content.Context
import android.provider.Settings
import android.util.Log
import com.memoryvault.app.core.data.room.DatabaseHealth
import com.memoryvault.app.core.data.room.DatabaseHealthReport
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the app does when it starts. After the phone has restarted (which it may have done by itself, in the middle of a
 * write) the database is checked, and damage is shown on the home screen. On every start, items still marked as being
 * processed are handed back to the background work, so a stopped import carries on without losing or repeating anything:
 * an item's chunks, vectors and status are written in one transaction, so it is either finished or not started.
 */
@Singleton
class RestartRecovery @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MemoryVaultDatabase,
) {
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    private fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** The report when a check was made (the first start after a restart), otherwise null. */
    suspend fun run(embeddingModel: String, requeue: (String) -> Unit): DatabaseHealthReport? = withContext(Dispatchers.IO) {
        if (DatabaseSafety.runningOnRecovery) return@withContext null
        val boots = bootCount()
        val report = if (boots != prefs.getInt(KEY_LAST_BOOT, NEVER)) {
            DatabaseHealth.check(database, embeddingModel).also {
                Log.i(TAG, "After a restart: $it")
                if (it.damaged) DatabaseSafety.recordFailure(context, "A check after the phone restarted found damage in the saved items: $it")
                prefs.edit().putInt(KEY_LAST_BOOT, boots).apply()
            }
        } else {
            null
        }
        database.memoryDao().getProcessingIds().forEach(requeue)
        report
    }

    companion object {
        private const val TAG = "RestartRecovery"
        const val PREFS = "restart_recovery"
        private const val KEY_LAST_BOOT = "last_boot_checked"
        private const val NEVER = -1
    }
}
