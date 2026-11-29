package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk

/**
 * A text planted to be found for every question ("hubness") shows up in far more result lists than any honest item.
 * This counts, over the last questions (each distinct question once), in how many of them a chunk was among the chunks
 * handed to the model, and calls a chunk a hub when that share is implausibly large.
 *
 * A hub is not removed (it may be a real item that simply matches many questions, like a daily log): when it came from
 * a file that arrived on its own, it is only moved behind the other chunks, so it cannot be the first thing the model
 * reads and cannot fill the context alone.
 */
class Hubness(
    /** Share of the questions a chunk may appear in before it is called a hub. */
    private val threshold: Double = 0.30,
    /** Fewer questions than this say nothing about what is normal. */
    private val minQuestions: Int = 20,
    /** Only this many of the latest questions are remembered. */
    private val window: Int = 200,
) {
    private val questions = ArrayDeque<Pair<String, Set<String>>>()
    private val counts = HashMap<String, Int>()

    /** Remembers which chunks answered [question]. The same question asked again does not count twice. */
    @Synchronized
    fun record(question: String, chunkIds: Collection<String>) {
        val key = question.trim().lowercase()
        if (questions.any { it.first == key }) return
        val ids = chunkIds.toSet()
        questions.addLast(key to ids)
        ids.forEach { counts.merge(it, 1, Int::plus) }
        while (questions.size > window) {
            questions.removeFirst().second.forEach { id ->
                val left = (counts[id] ?: 1) - 1
                if (left <= 0) counts.remove(id) else counts[id] = left
            }
        }
    }

    /** The chunks that were in more than [threshold] of the remembered questions (none until [minQuestions] have been asked). */
    @Synchronized
    fun hubs(): Set<String> {
        if (questions.size < minQuestions) return emptySet()
        val limit = questions.size * threshold
        return counts.filterValues { it > limit }.keys
    }

    /** [chunks] with the hubs that [automatic] says arrived on their own moved behind the rest; everything else keeps its place. */
    fun demote(chunks: List<Chunk>, automatic: (Chunk) -> Boolean): List<Chunk> {
        val hubs = hubs()
        if (hubs.isEmpty()) return chunks
        val (demoted, kept) = chunks.partition { it.id in hubs && automatic(it) }
        return kept + demoted
    }
}
