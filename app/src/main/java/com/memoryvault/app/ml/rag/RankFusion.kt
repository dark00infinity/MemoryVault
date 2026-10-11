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
    ): List<Chunk> {
        val chosen = ArrayList<Chunk>()
        val seenTexts = HashSet<String>()
        val perFile = HashMap<String, Int>()
        var budget = charBudget
        for (id in rankedIds) {
            if (chosen.size >= maxChunks) break
            val chunk = candidates[id] ?: continue
            if (!seenTexts.add(chunk.text.trim())) continue
            if (perFileCap != null && (perFile[chunk.fileId] ?: 0) >= perFileCap) continue
            if (chosen.isNotEmpty() && chunk.text.length > budget) continue
            budget -= chunk.text.length
            perFile.merge(chunk.fileId, 1, Int::plus)
            chosen.add(chunk)
        }
        return chosen
    }
}
