package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk

/** Reciprocal Rank Fusion and the final choice of which chunks go into the prompt. */
object RankFusion {

    const val RRF_K = 60
    const val DATE_BOOST = 1.0 / RRF_K

    /**
     * Fuses ranked id lists (best first) into one ranking. An id's score is the sum of
     * 1 / (k + rank) over every list it appears in, plus [boost] when it is in [boostedIds].
     * Ties keep first-seen order so results are deterministic.
     */
    fun fuse(
        rankings: List<List<String>>,
        boostedIds: Set<String> = emptySet(),
        boost: Double = DATE_BOOST,
    ): List<Pair<String, Double>> {
        val scores = LinkedHashMap<String, Double>()
        for (ranking in rankings) {
            // A repeated id within one list only counts at its best rank.
            ranking.distinct().forEachIndexed { index, id ->
                scores.merge(id, 1.0 / (RRF_K + index + 1)) { a, b -> a + b }
            }
        }
        if (boostedIds.isNotEmpty()) {
            for (id in scores.keys.toList()) {
                if (id in boostedIds) scores[id] = scores.getValue(id) + boost
            }
        }
        return scores.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }
}

/**
 * What one retrieval did, for the fusion diagnostic (research only; nothing reads it in the app): the ranked chunk ids of every
 * search channel, the fused order, the order after the date focus, the chunks chosen and why the others in the loaded list were passed over.
 */
class FusionTrace(
    val channels: Map<String, List<String>>,
    val fused: List<String>,
    val ranked: List<String>,
    val selected: List<String>,
    val skipped: Map<String, String>,
)

/** Picks the chunks that fit the prompt: bounded count and size, no duplicate text. */
object ContextSelector {

    /**
     * Walks [rankedIds] in order and keeps a chunk unless it is missing from [candidates],
     * repeats text already kept, exceeds [perFileCap] for its file, or would overflow
     * [charBudget]. The first chunk is always kept even if it alone is over budget, so a
     * question never ends up with an empty context just because one chunk is long.
     */
    fun select(
        rankedIds: List<String>,
        candidates: Map<String, Chunk>,
        maxChunks: Int,
        charBudget: Int,
        perFileCap: Int? = null,
        skipped: MutableMap<String, String>? = null,
        cost: (Chunk) -> Int = { it.text.length },
    ): List<Chunk> {
        val chosen = ArrayList<Chunk>()
        val seenTexts = HashSet<String>()
        val perFile = HashMap<String, Int>()
        var budget = charBudget
        for ((position, id) in rankedIds.withIndex()) {
            if (chosen.size >= maxChunks) {
                skipped?.let { reasons -> rankedIds.drop(position).forEach { reasons.putIfAbsent(it, "after the $maxChunks chosen") } }
                break
            }
            val chunk = candidates[id]
            if (chunk == null) { skipped?.put(id, "not loaded (too far down)"); continue }
            if (!seenTexts.add(chunk.text.trim())) { skipped?.put(id, "same text as a chunk already chosen"); continue }
            if (perFileCap != null && (perFile[chunk.fileId] ?: 0) >= perFileCap) { skipped?.put(id, "per-file cap of $perFileCap"); continue }
            val size = cost(chunk)
            if (chosen.isNotEmpty() && size > budget) { skipped?.put(id, "size budget"); continue }
            budget -= size
            perFile.merge(chunk.fileId, 1, Int::plus)
            chosen.add(chunk)
        }
        return chosen
    }
}
