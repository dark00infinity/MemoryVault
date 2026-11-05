package com.memoryvault.app

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.room.DatabaseHealth
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.di.DatabaseModule
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opens the app's own database, as the app does, and reports what it finds (tag HEALTH). Run it after each drill in
 * scripts/chaos.sh: the file must pass SQLCipher's integrity check and no chunk may be left without its item.
 *
 * Reads only; it changes nothing in the database.
 *   adb shell am instrument -w -e class com.memoryvault.app.HealthCheckTest com.memoryvault.app.test/androidx.test.runner.AndroidJUnitRunner
 */
@RunWith(AndroidJUnit4::class)
class HealthCheckTest {

    @Test
    fun theSavedItemsAreSound() {
        RealVaultGuard.require()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = DatabaseModule.openSafely(context, MemoryVaultDatabase.DATABASE_NAME)
        try {
            val models = java.io.File(context.filesDir, "models")
            val model = when {
                java.io.File(models, com.memoryvault.app.ml.model.EmbeddingModelCatalog.FILE_NAME).exists() ->
                    "${TextEmbedderEngine.EMBEDDING_GEMMA2_ID}-d${TextEmbedderEngine.DEFAULT_V2_DIMENSION}-p1"
                java.io.File(models, "embedding_gemma.task").exists() -> TextEmbedderEngine.EMBEDDING_GEMMA_ID
                else -> TextEmbedderEngine.BUNDLED_ID
            }
            val report = DatabaseHealth.check(db, model)
            Log.i("HEALTH", report.toString())
            assertEquals("SQLCipher integrity check: $report", 0, report.integrityProblems)
            assertEquals("chunks with no item: $report", 0, report.orphanChunks)
        } finally {
            db.close()
        }
    }
}
