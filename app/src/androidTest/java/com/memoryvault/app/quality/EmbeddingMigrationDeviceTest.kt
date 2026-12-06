package com.memoryvault.app.quality

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.ml.model.DownloadPolicy
import com.memoryvault.app.ml.model.EmbeddingModelCatalog
import com.memoryvault.app.ml.model.ModelDownloader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Task R2.5b/c: what happens when the search model becomes EmbeddingGemma 2.
 *
 *   downloadIsPinnedAndChecksummed   downloads the file from the catalog address into the cache folder, stops it part of the
 *                                    way, resumes it, and checks size and SHA-256 against the catalog (165 MB over the network).
 *   anExistingVaultIsReembedded      builds an in-memory vault with the first EmbeddingGemma, switches the engine to
 *                                    EmbeddingGemma 2, runs the app's own re-index and checks that every chunk now has a vector
 *                                    of the new model and that search finds the items.
 *
 * Neither touches the real vault, its folder or its settings (the vault here exists only in memory; the model files are read
 * from, and the download is written to, separate places).
 */
@RunWith(AndroidJUnit4::class)
class EmbeddingMigrationDeviceTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun downloadIsPinnedAndChecksummed() = runBlocking {
        val part = File(context.cacheDir, "migration_test/${EmbeddingModelCatalog.FILE_NAME}.part").apply { parentFile!!.mkdirs(); delete() }
        val downloader = ModelDownloader()
        try {
            // First attempt: cancelled when a tenth has arrived.
            var reached = 0
            val job: Job = launch(kotlinx.coroutines.Dispatchers.IO) {
                downloader.fetch(EmbeddingModelCatalog.DOWNLOAD_URL, part, EmbeddingModelCatalog.SIZE_BYTES) { reached = it }
            }
            while (job.isActive && reached < 10) kotlinx.coroutines.delay(100)
            job.cancel(CancellationException("test stop"))
            job.join()
            val partial = part.length()
            Log.i("MIGRATION", "stopped at $reached percent, $partial bytes on disk")
            assertTrue("something was written before the stop", partial in 1 until EmbeddingModelCatalog.SIZE_BYTES)

            // Second attempt resumes (or starts over if the server changed it) and finishes.
            val started = System.nanoTime()
            downloader.fetchWithRetry(EmbeddingModelCatalog.DOWNLOAD_URL, part, EmbeddingModelCatalog.SIZE_BYTES)
            Log.i("MIGRATION", "finished in ${(System.nanoTime() - started) / 1_000_000_000} s")
            assertEquals(EmbeddingModelCatalog.SIZE_BYTES, part.length())
            val actual = DownloadPolicy.sha256Hex(part)
            assertEquals("the file matches the pinned checksum", EmbeddingModelCatalog.SHA256, actual.lowercase())
        } finally {
            downloader.discard(part)
        }
    }

    @Test
    fun anExistingVaultIsReembedded() = runBlocking {
        val models = File(context.filesDir, "models")
        // Outside files/models: the app deletes its own copy of the first model once nothing is left to re-embed.
        val legacy = File(context.filesDir, "eg1/${EmbeddingModelCatalog.LEGACY_FILE_NAME}")
        val current = File(models, EmbeddingModelCatalog.FILE_NAME)
        assumeTrue("both search models must be on the phone (${legacy.path}, ${current.path})", legacy.exists() && current.exists())

        val docs = Corpus.docs.filter { it.kind == Kind.TEXT }
        val harness = QualityHarness.create(context, docs, embedderFile = legacy)
        val chunks = harness.db.chunkDao()
        val before = harness.engine.modelId
        val total = chunks.getChunkCount()
        Log.i("MIGRATION", "vault of ${docs.size} items, $total chunks, embedded by $before")
        assertTrue(total > 0)
        assertEquals("every chunk has a vector of the first model", 0, chunks.countNeedingEmbedding(before))

        val savedNames = docs.map { it.name }.toSet()
        val cases = Corpus.cases.filter { it.docs.isNotEmpty() && !it.notFound && savedNames.containsAll(it.docs) }.take(40)
        suspend fun hits(): Int = cases.count { case -> harness.store.search(case.question, 5).any { it.fileId in case.docs } }
        // Before the switch, as the first model finds them (the in-memory index is built from the stored vectors).
        val foundBefore = hits()
        Log.i("MIGRATION", "search before the switch: $foundBefore of ${cases.size} questions have the right item in the top five")
        // What the manager does when the new file is in place: drop the in-memory index, use the new model.
        harness.store.deleteAll()
        harness.engine.useModel(current)
        val after = harness.engine.modelId
        assertTrue("a different model id", before != after)
        assertEquals("all chunks wait for a new vector", total, chunks.countNeedingEmbedding(after))
        val started = System.nanoTime()
        harness.reindex()
        Log.i("MIGRATION", "re-embedded $total chunks in ${(System.nanoTime() - started) / 1_000_000} ms")
        assertEquals("nothing left to re-embed", 0, chunks.countNeedingEmbedding(after))
        assertEquals("no vector is a stand-in", total, chunks.getChunksWithEmbeddings().count { it.embeddingModel == after })

        // Search still finds the items.
        val foundAfter = hits()
        Log.i("MIGRATION", "search after the switch: $foundAfter of ${cases.size} questions have the right item in the top five")
        assertTrue("search works after the switch ($foundAfter of ${cases.size}, was $foundBefore)", foundAfter >= foundBefore - 2)
    }
}
