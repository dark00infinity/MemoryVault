package com.memoryvault.app.quality

import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Peak memory of an answer model (-e answerModel <file in models/>): the model is loaded and one long answer written while
 * memory is read every 200 ms. MemAvailable counts what the GPU holds as well, which the app's own figures do not. For the RAM
 * tiers of DeviceSupport (P7.4). Writes files/answer_memory.txt.
 */
@RunWith(AndroidJUnit4::class)
class AnswerModelMemoryTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun availableMb(): Long =
        File("/proc/meminfo").readLines().first { it.startsWith("MemAvailable") }.filter(Char::isDigit).toLong() / 1024

    private fun peakResidentMb(): Long =
        File("/proc/self/status").readLines().firstOrNull { it.startsWith("VmHWM") }?.filter(Char::isDigit)?.toLongOrNull()?.div(1024) ?: 0

    @Test
    fun peakMemory() = runBlocking {
        val harness = QualityHarness.create(context, Corpus.docs.take(12))
        assumeTrue("the answer model is not on the phone", harness.modelAvailable)
        val before = availableMb()
        var lowest = before
        var highestPss = 0L
        val running = AtomicBoolean(true)
        val sampler = Thread {
            while (running.get()) {
                lowest = minOf(lowest, availableMb())
                highestPss = maxOf(highestPss, Debug.getPss() / 1024)
                Thread.sleep(200)
            }
        }.apply { isDaemon = true; start() }
        val (_, answer) = harness.answer("What did I save about money and what were the amounts?")
        running.set(false)
        sampler.join(1_000)
        val line = "${harness.modelFile.name}: free before ${before} MB, lowest ${lowest} MB, used at peak ${before - lowest} MB, " +
            "app PSS peak $highestPss MB, app resident peak ${peakResidentMb()} MB, answer ${answer.length} characters"
        Log.i("QUALITY", line)
        File(context.filesDir, "answer_memory.txt").appendText(line + "\n")
    }
}
