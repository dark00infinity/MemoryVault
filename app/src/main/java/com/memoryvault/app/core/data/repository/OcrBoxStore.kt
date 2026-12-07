package com.memoryvault.app.core.data.repository

import android.content.Context
import com.memoryvault.app.ml.ocr.OcrLayoutResult
import com.memoryvault.app.ml.ocr.OcrLine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores recognised OCR line bounding boxes per image memory inside the app's encrypted private
 * storage (parallel to [ThumbnailStore]), so Viewer pixel highlighting and one-tap PII redaction
 * can map verified facts back to exact pixel regions without altering the Room database schema.
 */
@Singleton
class OcrBoxStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val folder: File get() = File(context.filesDir, FOLDER).apply { mkdirs() }
    private val cipher by lazy { FileCipher(context) }

    suspend fun save(memoryId: String, result: OcrLayoutResult) = withContext(Dispatchers.IO) {
        if (result.width <= 0 || result.height <= 0 || result.lines.isEmpty()) return@withContext
        val root = JSONObject().apply {
            put("w", result.width)
            put("h", result.height)
            put("text", result.text)
            val arr = JSONArray()
            for (line in result.lines) {
                arr.put(
                    JSONObject().apply {
                        put("t", line.text)
                        put("l", line.left)
                        put("top", line.top)
                        put("r", line.right)
                        put("b", line.bottom)
                    },
                )
            }
            put("lines", arr)
        }
        val file = File(folder, fileName(memoryId))
        runCatching<Unit> {
            file.delete()
            cipher.openOutput(file).use { it.write(root.toString().toByteArray(Charsets.UTF_8)) }
        }
    }

    suspend fun get(memoryId: String): OcrLayoutResult? = withContext(Dispatchers.IO) {
        val file = File(folder, fileName(memoryId))
        if (!file.exists()) return@withContext null
        runCatching {
            val raw = cipher.openInput(file).use { it.readBytes() }.toString(Charsets.UTF_8)
            val root = JSONObject(raw)
            val width = root.getInt("w")
            val height = root.getInt("h")
            val text = root.optString("text")
            val arr = root.getJSONArray("lines")
            val lines = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        OcrLine(
                            text = obj.getString("t"),
                            left = obj.getInt("l"),
                            top = obj.getInt("top"),
                            right = obj.getInt("r"),
                            bottom = obj.getInt("b"),
                        ),
                    )
                }
            }
            OcrLayoutResult(text = text, lines = lines, width = width, height = height)
        }.getOrNull()
    }

    fun delete(memoryId: String) {
        File(folder, fileName(memoryId)).delete()
    }

    private fun fileName(memoryId: String): String =
        memoryId.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".ocr"

    companion object {
        const val FOLDER = "ocr_boxes"
    }
}
