package com.memoryvault.app.quality

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.room.DatabaseHealth
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.ml.embedding.LiteRtEmbeddingBackend
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Release check: time and battery to index a large vault (-e items N, default 1,000), through the app's real path: text
 * recognition, chunks, search model, rests between items, and an encrypted database file.
 *
 * The run survives a restart of the phone: started again it checks the database and carries on from the items that are not
 * finished. -e fresh on starts over. -e waitUnplug on waits until the phone is unplugged, so that the battery figures mean
 * something; run it without "am instrument -w" so that pulling the cable does not stop it, and read files/index_scale.txt
 * afterwards. Every line is forced to disk. Pictures come from files/real, or are drawn from the test corpus when there are none
 * (Firebase Test Lab), so nothing personal leaves the phone.
 */
@RunWith(AndroidJUnit4::class)
class IndexingScaleTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val arguments get() = InstrumentationRegistry.getArguments()

    private fun plugged(): Boolean =
        (context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

    private fun battery(): String {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charge = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) / 1000
        val temperature = (status?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        return "battery $level% ($charge mAh left) ${temperature}C plugged=${plugged()}"
    }

    /** The same few pictures over and over, each copy a new item. */
    private fun pictures(harness: QualityHarness): List<File> {
        val real = File(context.filesDir, "real").listFiles { f -> f.extension == "jpg" }.orEmpty().sortedBy { it.name }
        if (real.isNotEmpty()) return real
        val drawn = File(context.cacheDir, "index_scale_drawn").apply { mkdirs() }
        return Corpus.docs.filter { it.lines.isNotEmpty() }.take(30).mapIndexed { i, doc ->
            File(drawn, "drawn_$i.png").apply { writeBytes(harness.png(doc.lines.take(30))) }
        }
    }

    @Test
    fun indexAThousandItems() = runBlocking {
        val items = arguments.getString("items")?.toIntOrNull() ?: 1000
        if (arguments.getString("fresh") == "on") {
            context.deleteDatabase(DATABASE)
            File(context.filesDir, REPORT).delete()
        }
        val out = FileOutputStream(File(context.filesDir, REPORT), true)
        fun say(line: String) {
            Log.i("QUALITY", line)
            out.write((line + "\n").toByteArray())
            out.flush()
            out.fd.sync()
        }
        if (arguments.getString("waitUnplug") == "on") {
            say("WAITING for the cable to be pulled")
            while (plugged()) delay(2_000)
        }
        val model = File(context.filesDir, "models/embeddinggemma-2-text-270m.litertlm").takeIf { it.exists() }
        val harness = QualityHarness.create(context, emptyList(), model, DATABASE)
        val already = harness.db.memoryDao().countMemories()
        if (already > 0) say("RESUME health: ${DatabaseHealth.check(harness.db, harness.engine.modelId)}")
        val pictures = pictures(harness)
        val copies = File(context.cacheDir, "index_scale").apply { deleteRecursively(); mkdirs() }
        val started = System.currentTimeMillis()
        val gpu = GpuBusy.Sampler()
        say("START $items items, $already already saved, ${battery()}")
        var done = 0
        for (i in 0 until items) {
            val id = "item_$i.jpg"
            if (harness.db.memoryDao().getMemoryById(id)?.status == MemoryStatus.READY.name) continue
            val copy = pictures[i % pictures.size].copyTo(File(copies, id), overwrite = true)
            harness.addImage(copy, System.currentTimeMillis())
            copy.delete()
            done++
            if (done % 100 == 0) say("$done more items in ${(System.currentTimeMillis() - started) / 1000} s, ${battery()}, ${gpu.summary()}")
        }
        val report = DatabaseHealth.check(harness.db, harness.engine.modelId)
        say("END $done more items in ${(System.currentTimeMillis() - started) / 1000} s, ${battery()}, ${gpu.stop()}, embedding on ${LiteRtEmbeddingBackend.activeBackend}, $report")
        assertEquals(items, report.items)
        assertEquals("indexing never uses the GPU", "CPU", LiteRtEmbeddingBackend.activeBackend)
        assertTrue(report.toString(), report.sound)
        harness.db.close()
    }

    private companion object {
        const val DATABASE = "index_scale.db"
        const val REPORT = "index_scale.txt"
    }
}
