package com.memoryvault.app.core.data.room

/**
 * Builds full-text MATCH expressions from user text for the FTS tables.
 *
 * Each word becomes a quoted phrase, so the table's own tokenizer splits it exactly as it split the saved text (any
 * script, and identifiers such as "AI-101" become the phrase "ai 101"), and nothing the user types can act as query
 * syntax: there are no operators inside quotes, and the only characters that could break out (the double quote) and
 * change matching (the asterisk) are removed. A word of [PREFIX_MIN] or more characters that ends in a letter or digit
 * also matches longer words that start with it ("bill" finds "bills"); unlike the earlier LIKE search, a word never
 * matches inside another word ("rent" does not find "parents").
 */
object FtsQuery {

    /** Shorter words only match exactly: as prefixes they would match too much ("my" in "mystery"). */
    const val PREFIX_MIN = 4

    /** The MATCH expression for one word, or null when it holds nothing to search for (only punctuation). */
    fun term(word: String): String? = quoted(word)

    /** The MATCH expression for [text] as a phrase: its words next to each other, in order. Null when there are none. */
    fun phrase(text: String): String? = quoted(text.trim().replace(WHITESPACE, " "))

    private fun quoted(raw: String): String? {
        val cleaned = raw.filter { it != '"' && it != '*' }.trim()
        if (cleaned.none { it.isLetterOrDigit() }) return null
        val prefix = cleaned.length >= PREFIX_MIN && cleaned.last().isLetterOrDigit()
        return if (prefix) "\"$cleaned*\"" else "\"$cleaned\""
    }

    private val WHITESPACE = Regex("""\s+""")
}
