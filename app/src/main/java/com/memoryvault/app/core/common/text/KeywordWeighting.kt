package com.memoryvault.app.core.common.text

import kotlin.math.ln

data class WeightedWord(val word: String, val weight: Double)

/**
 * Chooses which words of a question are worth searching for, using the user's own data instead
 * of a hand-written stop-word list: a word that appears in no stored text cannot match anything,
 * and a word that appears in most of it ("the", "is", "my") does not help tell items apart.
 * Rarer words get a higher weight (inverse document frequency), in any language.
 */
object KeywordWeighting {

    const val MAX_WORDS = 8

    /** Above this share of all stored items a word is treated as filler... */
    const val COMMON_SHARE = 0.5

    /** ...but only once there is enough stored text for "common" to mean something. */
    const val MIN_ITEMS_FOR_COMMON_RULE = 20

    fun weight(documentFrequency: Int, totalDocuments: Int): Double =
        ln((totalDocuments + 1.0) / (documentFrequency + 0.5))

    /** A word needs at least this share of the best possible weight to count as a rare, telling word. */
    const val TELLING_SHARE = 0.6

    /**
     * True when [word] is rare enough in a collection of [totalDocuments] to tell items apart
     * ("insurance" in a few items), as opposed to a word that is merely present in a fair share of
     * them ("my", "bill"). Used to judge whether a keyword match is real evidence.
     */
    fun isTelling(word: WeightedWord, totalDocuments: Int): Boolean =
        totalDocuments > 0 && word.weight >= TELLING_SHARE * weight(0, totalDocuments)

    /**
     * [documentFrequency] maps each distinct question word (in question order) to the number of
     * stored items containing it. Returns up to [max] words, most informative first; equal weights
     * keep question order.
     */
    fun select(
        documentFrequency: Map<String, Int>,
        totalDocuments: Int,
        max: Int = MAX_WORDS,
    ): List<WeightedWord> {
        if (totalDocuments <= 0 || max <= 0) return emptyList()
        val enforceCommonRule = totalDocuments >= MIN_ITEMS_FOR_COMMON_RULE
        return documentFrequency.entries
            .filter { (word, df) ->
                df > 0 &&
                    !isSingleLetter(word) &&
                    !(enforceCommonRule && df > totalDocuments * COMMON_SHARE)
            }
            .map { (word, df) -> WeightedWord(word, weight(df, totalDocuments)) }
            .sortedByDescending { it.weight } // stable: ties keep question order
            .take(max)
    }

    /** A lone letter says nothing on its own; a lone digit can ("5"). */
    private fun isSingleLetter(word: String): Boolean = word.length == 1 && !word[0].isDigit()
}
