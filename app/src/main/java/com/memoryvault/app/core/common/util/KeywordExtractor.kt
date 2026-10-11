package com.memoryvault.app.core.common.util

/**
 * Turns a natural-language question into the few words worth searching for literally.
 * A LIKE search for the whole sentence ("when is my insurance premium due") almost never
 * matches stored text, but its content words ("insurance", "premium") do.
 */
object KeywordExtractor {

    private val TOKEN = Regex("[\\p{L}\\p{N}\\p{M}]+(?:[-_.][\\p{L}\\p{N}\\p{M}]+)*")

    private val STOP_WORDS = setOf(
        // question and filler words
        "the", "and", "for", "are", "was", "were", "you", "your", "with", "that", "this", "these",
        "those", "what", "when", "where", "which", "who", "whom", "whose", "how", "why", "did",
        "does", "doing", "have", "has", "had", "can", "could", "would", "should", "will", "shall",
        "from", "into", "about", "there", "their", "them", "then", "than", "any", "all", "not",
        "but", "please", "tell", "show", "find", "give", "get", "got", "list", "summarise",
        "summarize", "summary", "mine", "our", "ours", "his", "her", "him", "she", "its", "out",
        "off", "has", "been", "being", "some", "more", "much", "many", "need", "want", "know",
        // words that describe saving, not content
        "saved", "save", "uploaded", "upload", "stored", "added",
        // date words are handled by the date logic, not by text matching
        "today", "yesterday", "tomorrow", "week", "month", "year", "ago", "last", "days", "day",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "january", "february", "march", "april", "june", "july", "august", "september",
        "october", "november", "december", "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug",
        "sep", "sept", "oct", "nov", "dec",
    )

    /**
     * Up to [max] distinct keywords in their original order. Short words are dropped unless they
     * contain a digit (so "4821" and "LV-5521" survive); when there are too many, the longest,
     * which are the most specific, are kept.
     */
    fun extract(query: String, max: Int = 6): List<String> {
        if (query.isBlank() || max <= 0) return emptyList()
        val distinct = TOKEN.findAll(query.lowercase())
            .map { it.value }
            .filter { isUseful(it) }
            .distinct()
            .toList()
        if (distinct.size <= max) return distinct
        val keep = distinct.sortedByDescending { it.length }.take(max).toSet()
        return distinct.filter { it in keep }
    }

    private fun isUseful(token: String): Boolean {
        if (token in STOP_WORDS) return false
        val hasDigit = token.any { it.isDigit() }
        return if (hasDigit) token.length >= 2 else token.length >= 3
    }
}
