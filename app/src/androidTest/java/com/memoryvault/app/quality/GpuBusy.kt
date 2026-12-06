package com.memoryvault.app.quality

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicBoolean

/**
 * How busy the phone's GPU is, in percent, read from the kernel through the shell. Null on a phone that does not offer the
 * figure. The screen draws with the GPU too, so a few percent while it is on is normal.
 */
object GpuBusy {

    fun now(): Int? = runCatching {
        val pipe = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("cat /sys/kernel/gpu/gpu_busy")
        ParcelFileDescriptor.AutoCloseInputStream(pipe).bufferedReader().use { it.readText() }.filter(Char::isDigit).toIntOrNull()
    }.getOrNull()

    /** Reads the figure once a second in the background until [stop]. */
    class Sampler {
        private val running = AtomicBoolean(true)
        private val samples = ArrayList<Int>()
        private val thread = Thread {
            while (running.get()) {
                now()?.let { synchronized(samples) { samples.add(it) } }
                Thread.sleep(1_000)
            }
        }.apply { isDaemon = true; start() }

        /** Stops and sums up what was seen. */
        fun stop(): String {
            running.set(false)
            thread.join(2_000)
            return summary()
        }

        fun summary(): String = synchronized(samples) {
            if (samples.isEmpty()) "GPU busy: not available" else "GPU busy: mean ${samples.average().toInt()}%, peak ${samples.max()}%, ${samples.size} samples"
        }
    }
}
