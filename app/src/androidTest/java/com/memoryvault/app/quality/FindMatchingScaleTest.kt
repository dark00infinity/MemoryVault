package com.memoryvault.app.quality

import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.MemoryEntity
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Times ChunkDao.findMatching (date-ordered, LIMIT outside the full-text subquery) against the old shape (LIMIT inside)
 * on a database of N chunks where one word is in every chunk. Arguments: -e chunks 20000. Results: log tag FINDSCALE.
 */
@RunWith(AndroidJUnit4::class)
class FindMatchingScaleTest {
    private fun say(line: String) = Log.i("FINDSCALE", line)

    @Test
    fun scale() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val count = args.getString("chunks")?.toIntOrNull() ?: 20_000
        val db = Room.inMemoryDatabaseBuilder(context, MemoryVaultDatabase::class.java).build()
        val filler = "Synthetic chunk of saved text used to size the database like real items invoice total due. ".repeat(4)
        val now = System.currentTimeMillis()
        val items = count / 3
        for (start in 0 until items step 500) {
            for (i in start until minOf(items, start + 500)) {
                db.memoryDao().insertMemory(
                    MemoryEntity(
                        id = "f$i", filename = "f$i", title = "f$i", uploadDate = now - i * 60_000L, modifiedDate = now,
                        mimeType = "text/plain", size = 1, tags = "", userNote = "", ocrText = "", extractedText = "",
                        chunkIds = "", localPath = "", status = "READY", type = "TEXT", errorMessage = "",
                        capturedDate = if (i % 2 == 0) now - i * 3_600_000L else 0L,
                    ),
                )
                db.chunkDao().insertChunks((0 until 3).map { k -> ChunkEntity("c${i}_$k", "$filler rare${if (i % 997 == 0) "needle" else ""} $i", "f$i", k) })
            }
        }
        val dao = db.chunkDao()
        val raw = db.openHelper.writableDatabase
        for (term in listOf("invoice", "needle", "invoice OR needle")) {
            dao.findMatching(term, 300) // warm up
            var t = System.nanoTime()
            repeat(5) { dao.findMatching(term, 300) }
            val newMs = (System.nanoTime() - t) / 5 / 1_000_000
            t = System.nanoTime()
            repeat(5) {
                raw.query("SELECT * FROM chunks WHERE rowid IN (SELECT docid FROM chunks_fts WHERE chunks_fts MATCH '$term' LIMIT 300)").use { c -> while (c.moveToNext()) { } }
            }
            val oldMs = (System.nanoTime() - t) / 5 / 1_000_000
            say("chunks=$count term='$term' hits=${dao.countMatching(term)} new=${newMs}ms old=${oldMs}ms")
        }
        db.close()
    }
}
