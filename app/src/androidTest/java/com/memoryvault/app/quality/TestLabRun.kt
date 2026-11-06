package com.memoryvault.app.quality

import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.repository.ModelCatalog
import com.memoryvault.app.ml.model.DownloadPolicy
import com.memoryvault.app.ml.model.EmbeddingModelCatalog
import com.memoryvault.app.ml.model.ModelDownloader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.JUnitCore
import org.junit.runner.Request
import org.junit.runner.RunWith
import java.io.File

/**
 * One whole run on a rented phone (scripts/testlab.sh): downloads the two models from the app's pinned addresses, then runs the
 * indexing test and the long-document answers, and leaves the results where Firebase Test Lab can collect them. It uses the
 * test corpus and drawn pictures only: nothing personal goes to the rented phone.
 *
 * A phone that freezes and restarts ends the run without a result; files/testlab_boot.txt and the device log then show how far it got.
 */
@RunWith(AndroidJUnit4::class)
class TestLabRun {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val results get() = File(context.getExternalFilesDir(null), "testlab").apply { mkdirs() }

    private fun say(line: String) {
        Log.i("TESTLAB", line)
        File(results, "run.txt").appendText(line + "\n")
    }

    private suspend fun fetch(url: String, target: File, size: Long, sha256: String) {
        if (target.length() == size) return
        target.parentFile!!.mkdirs()
        val part = File(target.path + ".part")
        ModelDownloader().fetchWithRetry(url, part, size)
        assertEquals("checksum of ${target.name}", sha256, DownloadPolicy.sha256Hex(part).lowercase())
        part.renameTo(target)
    }

    private fun run(type: Class<*>, method: String) {
        val started = System.currentTimeMillis()
        val outcome = JUnitCore().run(Request.method(type, method))
        say("${type.simpleName}#$method: ${outcome.runCount - outcome.failureCount} of ${outcome.runCount} passed, ignored ${outcome.ignoreCount}, ${(System.currentTimeMillis() - started) / 1000} s")
        outcome.failures.take(3).forEach { say("  ${it.message?.take(300)}") }
    }

    @Test
    fun everything() = runBlocking {
        val boots = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        say("${Build.MANUFACTURER} ${Build.MODEL} ${Build.HARDWARE} SoC ${Build.SOC_MODEL}, Android ${Build.VERSION.RELEASE}, build ${Build.DISPLAY}, boot count $boots")
        val models = File(context.filesDir, "models")
        fetch(EmbeddingModelCatalog.DOWNLOAD_URL, File(models, EmbeddingModelCatalog.FILE_NAME), EmbeddingModelCatalog.SIZE_BYTES, EmbeddingModelCatalog.SHA256)
        val answer = ModelCatalog.GEMMA_GPU
        fetch(answer.downloadUrl, File(models, "${answer.id}.litertlm"), answer.sizeBytes, answer.expectedSha256)
        say("models ready")
        run(IndexingScaleTest::class.java, "indexAThousandItems")
        run(LongDocQualityTest::class.java, "answersAreCorrect")
        context.filesDir.listFiles { f -> f.name.startsWith("outcomes_") || f.name.startsWith("index_") }.orEmpty()
            .forEach { it.copyTo(File(results, it.name), overwrite = true) }
        say("finished")
    }
}
