package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Text chunker: it targets about 2,000 characters with 20% overlap, splitting on paragraph, line and sentence
 * boundaries.
 */
@Singleton
class Chunker @Inject constructor() {

    /** Which chunker made the chunks (stored with the item). 2 was a token-budget chunker that gave no better answers. */
    val version: Int = 1

    private val targetChars = 2000
    private val minChars = 600
    private val overlapRatio = 0.2f


    private val separators = listOf("\n\n", "\n", ". ", "! ", "? ", "; ", ", ", " ")

    fun chunk(text: String, fileId: String): List<Chunk> {
        if (text.isBlank()) return emptyList()
        val cleaned = text.replace("\r\n", "\n").replace("\r", "\n")
        val rawChunks = splitRecursive(cleaned, separators, targetChars)
        val withOverlap = applyOverlap(rawChunks, overlapRatio)
        return withOverlap.mapIndexed { index, chunkText ->
            Chunk(
                id = UUID.randomUUID().toString(),
                text = chunkText.trim(),
                fileId = fileId,
                chunkIndex = index,
            )
        }.filter { it.text.isNotBlank() }
    }

    private fun splitRecursive(text: String, separators: List<String>, targetSize: Int): List<String> {
        if (text.length <= targetSize) return listOf(text)
        if (separators.isEmpty()) return splitBySize(text, targetSize)
        val sep = separators.first()
        val remainingSeps = separators.drop(1)
        val parts = text.split(sep)
        val result = mutableListOf<String>()
        val current = StringBuilder()
        for (part in parts) {
            if (current.isNotEmpty() && current.length + part.length + sep.length > targetSize) {
                if (current.length > minChars) {
                    result.add(current.toString())
                    current.clear()
                    current.append(part)
                } else {
                    current.append(sep).append(part)
                    if (current.length > targetSize) {
                        result.add(current.toString())
                        current.clear()
                    }
                }
            } else {
                if (current.isNotEmpty()) current.append(sep)
                current.append(part)
            }
        }
        if (current.isNotEmpty()) result.add(current.toString())
        if (result.size <= 1 && text.length > targetSize) {
            return splitRecursive(text, remainingSeps, targetSize)
        }
        return result.flatMap { chunk ->
            if (chunk.length > targetSize * 2) splitRecursive(chunk, remainingSeps, targetSize)
            else listOf(chunk)
        }
    }

    private fun splitBySize(text: String, size: Int): List<String> {
        val pieces = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + size, text.length)
            // Don't cut between the two halves of an emoji or other supplementary character.
            if (end < text.length && end - start > 1 && Character.isHighSurrogate(text[end - 1])) end--
            pieces.add(text.substring(start, end))
            start = end
        }
        return pieces
    }

    private fun applyOverlap(chunks: List<String>, ratio: Float): List<String> {
        if (chunks.size <= 1) return chunks
        val overlapSize = (chunks.first().length * ratio).toInt().coerceAtLeast(50)
        val result = mutableListOf(chunks.first())
        for (i in 1 until chunks.size) {
            val prev = chunks[i - 1]
            val overlap = prev.takeLast(overlapSize.coerceAtMost(prev.length))
            result.add(overlap + chunks[i])
        }
        return result
    }
}
