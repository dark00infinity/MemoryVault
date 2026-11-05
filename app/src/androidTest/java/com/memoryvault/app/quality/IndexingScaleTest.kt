package com.memoryvault.app.quality

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Release check: time and battery to index a large vault. Reads the pictures in files/real over and over (each copy a new
 * item, -e items N, default 1,000) through the app's real path: text recognition, chunks, search model, encrypted store is
 * left out (the vault is in memory). Battery figures only mean something with the phone unplugged. Writes
 * files/index_scale.txt, one line every 100 items, so a run that is cut short still says how far it got.
 */
@RunWith(AndroidJUnit4::class)
class IndexingScaleTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun battery(): String {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charge = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) / 1000
        val plugged = status?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val temperature = (status?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        return "battery $level% ($charge mAh left) ${temperature}C plugged=${plugged != 0}"
    }

    @Test
    fun indexAThousandItems() = runBlocking {
        val items = InstrumentationRegistry.getArguments().getString("items")?.toIntOrNull() ?: 1000
        val pictures = File(context.filesDir, "real").listFiles { f -> f.extension == "jpg" }.orEmpty().sortedBy { it.name }
        assumeTrue("no pictures in files/real", pictures.isNotEmpty())
        val harness = QualityHarness.create(context, emptyList())
        val report = File(context.filesDir, "index_scale.txt").apply { delete() }
        fun say(line: String) {
            Log.i("QUALITY", line)
            report.appendText(line + "\n")
        }
        val copies = File(context.cacheDir, "index_scale").apply { deleteRecursively(); mkdirs() }
        val started = System.currentTimeMillis()
        say("START $items items, ${battery()}")
        for (i in 0 until items) {
            val copy = pictures[i % pictures.size].copyTo(File(copies, "item_$i.jpg"), overwrite = true)
            harness.addImage(copy, System.currentTimeMillis())
            copy.delete()
            if ((i + 1) % 100 == 0) say("${i + 1} items in ${(System.currentTimeMillis() - started) / 1000} s, ${battery()}")
        }
        say("END $items items in ${(System.currentTimeMillis() - started) / 1000} s, ${battery()}, ${harness.db.chunkDao().getChunkCount()} chunks")
        assertEquals(items, harness.db.memoryDao().countMemories())
    }
}
