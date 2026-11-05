package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.room.DatabaseHealth
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.ml.storage.RestartRecovery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Indexing that is stopped dead picks up again with nothing lost and nothing doubled, on an encrypted database file.
 *
 *   stoppedIndexingResumes   in one run: stops the work part of the way, closes the file, opens it again. In every test run.
 *   -e phase start           saves the items, reads half and then keeps reading slowly, for scripts/restart_check.sh to kill
 *   -e phase verify          after the kill or the restart: the check and the resume that the app does when it starts
 *
 * The real vault is not touched: this database has a name of its own. On the Galaxy S24 with its first firmware,
 * stoppedIndexingResumes restarts the phone in about half of its runs (a freeze of the phone, not a failure of the test), which
 * makes it the quickest way to reproduce that freeze. -e sharedEngine on uses the app's own engine.
 */
@RunWith(AndroidJUnit4::class)
class RestartRecoveryDeviceTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val phase get() = InstrumentationRegistry.getArguments().getString("phase")
    // -e keepFiles on: every run has its own files and deletes nothing, to see whether deleting takes part in the freeze.
    private val keepFiles get() = InstrumentationRegistry.getArguments().getString("keepFiles") == "on"
    private val runId = System.currentTimeMillis()
    private val database get() = if (keepFiles) "restart_check_$runId.db" else DATABASE
    private val folder get() = File(context.filesDir, if (keepFiles) "restart_check_$runId" else "restart_check").apply { mkdirs() }
    private val model get() = File(context.filesDir, "models/embeddinggemma-2-text-270m.litertlm").takeIf { it.exists() }

    private fun word(i: Int) = "marker${i}zq"

    private suspend fun open() = QualityHarness.create(context, emptyList(), model, database)

    private fun clean() {
        if (keepFiles) return
        context.deleteDatabase(DATABASE)
        folder.deleteRecursively()
        context.getSharedPreferences(RestartRecovery.PREFS, 0).edit().clear().commit()
    }

    /** Saves every item first, as an import does, with a word found nowhere else. */
    private suspend fun saveAll(harness: QualityHarness) {
        for (i in 0 until ITEMS) {
            val file = File(folder, "item_$i.txt")
            // Forced to disk, as the app's own file store does: after a real restart an unsynced file came back as zeros.
            java.io.FileOutputStream(file).use {
                it.write(("Receipt number ${word(i)}.\n" + Corpus.docs[i % Corpus.docs.size].lines.joinToString("\n")).toByteArray())
                it.fd.sync()
            }
            harness.addPending(file, MemoryType.TEXT, "text/plain")
        }
    }

    private suspend fun verify() {
        val harness = open()
        val leftOver = ArrayList<String>()
        // The check itself, not through RestartRecovery: the app's own start in this process has already noted this boot.
        val first = DatabaseHealth.check(harness.db, harness.engine.modelId)
        RestartRecovery(context, harness.db).run(harness.engine.modelId) { leftOver.add(it) }
        Log.i("RESTART", "after the stop: $first, ${leftOver.size} items to finish")
        assertTrue("the file is sound after the stop: $first", first.sound)
        leftOver.forEach { harness.process(it) }
        harness.reindex()
        val report = DatabaseHealth.check(harness.db, harness.engine.modelId)
        Log.i("RESTART", "after the resume: $report")
        assertTrue("sound: $report", report.sound)
        assertEquals("no item lost or doubled: $report", ITEMS, report.items)
        assertEquals("every item finished: $report", 0, report.itemsStillProcessing)
        assertEquals("every chunk has a vector: $report", 0, report.chunksWithoutVector)
        for (i in 0 until ITEMS) {
            val memory = harness.db.memoryDao().getMemoryById("item_$i.txt")
            assertEquals("item $i", MemoryStatus.READY.name, memory?.status)
            val found = harness.db.chunkDao().getChunksForFile("item_$i.txt").filter { word(i) in it.text }
            assertEquals("item $i has its text exactly once", 1, found.size)
        }
        RestartRecovery(context, harness.db).run(harness.engine.modelId) { error("item $it left over") }
        harness.db.close()
        clean()
    }

    @Test
    fun stoppedIndexingResumes() = runBlocking {
        assumeTrue("the phases run from scripts/restart_check.sh", phase == null)
        clean()
        val harness = open()
        saveAll(harness)
        val work = launch(Dispatchers.Default) { for (i in 0 until ITEMS) harness.process("item_$i.txt") }
        val poll = InstrumentationRegistry.getArguments().getString("pollMillis")?.toLongOrNull() ?: 5L
        while (harness.db.memoryDao().getProcessingIds().size > ITEMS / 2) delay(poll)
        work.cancel()
        work.join()
        harness.db.close()
        verify()
    }

    @Test
    fun startPhase() = runBlocking {
        assumeTrue(phase == "start")
        clean()
        val harness = open()
        saveAll(harness)
        for (i in 0 until ITEMS) {
            harness.process("item_$i.txt")
            Log.i("RESTART", "finished $i")
            if (i >= ITEMS / 2) delay(1_000)
        }
    }

    @Test
    fun verifyPhase() = runBlocking {
        assumeTrue(phase == "verify")
        verify()
    }

    private companion object {
        const val DATABASE = "restart_check.db"
        const val ITEMS = 40
    }
}
