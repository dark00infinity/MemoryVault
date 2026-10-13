package com.memoryvault.app.core.common.text

/**
 * Finds where the words that matched a question sit inside a piece of saved text, so the screen can
 * show the evidence with those words marked. Works on whole words (as the tokenizer defines them),
 * not on substrings, and needs no word list: the caller passes the words that were actually used
 * to find the text.
 */
object Highlighter {

    private const val MIN_STEM_LENGTH = 4

    /** Character ranges in [text] of every word that equals one of [words] (case-insensitive). */
    fun ranges(text: String, words: Collection<String>): List<IntRange> {
        if (text.isEmpty() || words.isEmpty()) return emptyList()
        val wanted = words.map { it.lowercase() }.toSet()
        return WordTokenizer.words(text)
            .filter { word -> word.text in wanted || wanted.any { isStem(it, word.text) } }
            .map { it.start until it.end }
    }

    /** "renew" marks "renews" and "renewal" (a word of 4+ letters that the other starts with). */
    private fun isStem(queryWord: String, textWord: String): Boolean =
        queryWord.length >= MIN_STEM_LENGTH && textWord.startsWith(queryWord)

    /**
     * A short piece of [text] of at most [maxLength] characters that contains the first matching
     * word, starting at a word boundary a little before it, with "…" marking cut ends. Falls back
     * to the start of the text when no word matches.
     */
    fun excerpt(text: String, words: Collection<String>, maxLength: Int = 200): String {
        val clean = text.trim()
        if (clean.length <= maxLength) return clean
        val first = ranges(clean, words).firstOrNull()
        val start = if (first == null) 0 else wordStartBefore(clean, first.first - maxLength / 4)
        val end = wordEndAfter(clean, minOf(clean.length, start + maxLength))
        val body = clean.substring(start, end).trim()
        return (if (start > 0) "…" else "") + body + (if (end < clean.length) "…" else "")
    }

    private fun wordStartBefore(text: String, index: Int): Int {
        var i = index.coerceIn(0, text.length)
        if (i == 0) return 0
        while (i > 0 && !text[i - 1].isWhitespace()) i--
        return i
    }

    /** [index] moved back to the end of the previous whole word when it falls inside one. */
    private fun wordEndAfter(text: String, index: Int): Int {
        val end = index.coerceIn(0, text.length)
        if (end >= text.length || end == 0 || text[end].isWhitespace() || text[end - 1].isWhitespace()) return end
        var i = end
        while (i > 0 && !text[i - 1].isWhitespace()) i--
        return if (i == 0) end else i
    }
}
