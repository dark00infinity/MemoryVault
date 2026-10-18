package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.text.WeightedWord

/**
 * Tells a question that one saved item answers from one that several items could answer equally
 * well ("what is my insurance policy number" when there is a car, a bike and a health policy).
 *
 * The signal is how the question's words are spread over the items, not what the words mean, so it
 * works in any language: when two or more items contain essentially all of the question's
 * informative words, nothing in the question tells them apart, and picking one is a guess. A word
 * that only one item contains ("car") breaks the tie, because that item then covers more.
 */
object AmbiguityDetector {

    /** An item must hold this share of the question's total word weight to count as a full match. */
    const val MIN_COVERAGE = 0.85

    /** Items whose score is within this share of the best are treated as equally good. */
    const val TIE_SHARE = 0.05

    /** Never more than this many candidates are named. */
    const val MAX_CANDIDATES = 4

    /**
     * The ids of the items that tie for the best match, best first, or null when one item stands
     * out, the question has no informative word, or too many items tie to name.
     */
    fun candidates(itemScores: Map<String, Double>, keywords: List<WeightedWord>): List<String>? {
        if (keywords.isEmpty() || itemScores.size < 2) return null
        val total = keywords.sumOf { it.weight }
        val best = itemScores.values.max()
        if (best < MIN_COVERAGE * total) return null
        val tied = itemScores.entries
            .filter { it.value >= best * (1 - TIE_SHARE) }
            .sortedByDescending { it.value }
            .map { it.key }
        return tied.takeIf { it.size in 2..MAX_CANDIDATES }
    }
}
