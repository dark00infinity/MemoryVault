package com.memoryvault.app.quality

import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.room.ChunkEntity
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.ml.embedding.EmbedRole
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import com.memoryvault.app.ml.rag.EmbeddingService
import com.memoryvault.app.ml.vector.VectorStore
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random

/**
 * Stress test of the vector store on a real phone: fills a database with N synthetic chunks (768
 * dimensions, clustered like real text) plus one real document, then times the first search (which
 * builds the in-memory index), later searches, and the memory used. Arguments:
 * -e chunks 10000   -e embedder models/embedding_gemma.task
 * Results go to the log, tag SCALE.
 */
@RunWith(AndroidJUnit4::class)
class VectorScaleTest {

    private fun say(line: String) = Log.i("SCALE", line)

    private fun usedHeapMb(): Long {
        repeat(3) { System.gc() }
        val runtime = Runtime.getRuntime()
        return (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
    }

    private fun bytes(vector: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(vector.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        vector.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    @Test
    fun scale() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val modelFile = File(context.filesDir, args.getString("embedder") ?: "models/embedding_gemma.task")
        assumeTrue("embedding model missing", modelFile.exists())
        val count = args.getString("chunks")?.toIntOrNull() ?: 10_000
        val dims = 768

        val db = Room.inMemoryDatabaseBuilder(context, MemoryVaultDatabase::class.java).build()
        val engine = TextEmbedderEngine(context).apply { useModel(modelFile) }
        val store = VectorStore(EmbeddingService(engine), db.chunkDao())

        val random = Random(7)
        val centres = Array(200) { FloatArray(dims) { random.nextGaussian().toFloat() } }
        fun unit(v: FloatArray): FloatArray {
            var n = 0.0
            for (x in v) n += (x * x).toDouble()
            val s = (1.0 / Math.sqrt(n)).toFloat()
            return FloatArray(v.size) { v[it] * s }
        }
        val filler = "Synthetic chunk of saved text used to size the database like real items. ".repeat(4)

        val t0 = System.currentTimeMillis()
        var inserted = 0
        while (inserted < count) {
            val batch = (inserted until minOf(count, inserted + 500)).map { i ->
                val c = centres[random.nextInt(centres.size)]
                val v = unit(FloatArray(dims) { c[it] + 0.9f * random.nextGaussian().toFloat() })
                ChunkEntity("c$i", "$filler $i", "f${i / 3}", i % 3, bytes(v))
            }
            db.chunkDao().insertChunks(batch)
            inserted += batch.size
        }
        // one real document with a real embedding, to check the right item still comes first
        val real = "Car insurance with ICICI Lombard, policy IL-55120. Renews on 13 November 2026. Premium Rs 9,800."
        val realVector = engine.embed(real, EmbedRole.DOCUMENT)!!
        db.chunkDao().insertChunks(listOf(ChunkEntity("real", real, "freal", 0, bytes(realVector))))
        say("SEED chunks=${count + 1} dims=$dims seconds=${(System.currentTimeMillis() - t0) / 1000} maxHeapMb=${Runtime.getRuntime().maxMemory() / (1024 * 1024)}")

        val before = usedHeapMb()
        val e0 = System.currentTimeMillis()
        engine.embed("when does my car insurance renew", EmbedRole.QUERY)
        val embedMs = System.currentTimeMillis() - e0

        val s0 = System.currentTimeMillis()
        val first = store.search("when does my car insurance renew", topK = 20)
        val firstMs = System.currentTimeMillis() - s0
        val afterBuild = usedHeapMb()

        val times = (1..5).map {
            val t = System.currentTimeMillis()
            store.search("when does my car insurance renew", topK = 20)
            System.currentTimeMillis() - t
        }
        val rankOfReal = first.indexOfFirst { it.chunkId == "real" }
        say(
            "RESULT chunks=${count + 1} embedQueryMs=$embedMs firstSearchMs=$firstMs laterSearchMs=${times.sorted()[2]} " +
                "heapBeforeMb=$before heapAfterMb=$afterBuild realRank=$rankOfReal",
        )
        db.close()
    }
}
