package com.memoryvault.app.ml.rag

import kotlin.math.ceil

/**
 * Estimates how many tokens the search model will count in a text, without a tokenizer (none runs on the phone).
 *
 * The search model rejects a text of more than 512 tokens. Measured on a Galaxy S24 (3 November 2026): plain English prose
 * is accepted up to about 1,500 characters and rejected at 2,000 (about 3.4 characters per token); a bill, with its numbers
 * and codes, is accepted to about 1,100-1,200 characters and rejected from 1,250 (about 2.2 per token). Devanagari was not
 * measured; 2.3 is the starting value from the research notes. The ratios below are lower than the measured ones on
 * purpose: an estimate that is too high only makes a chunk shorter, one that is too low makes it unreadable to the model.
 */
object TokenEstimate {

    const val PROSE = 3.0
    const val NUMERIC = 1.9
    const val DEVANAGARI = 2.0

    /** Characters per token expected for [text]. */
    fun charsPerToken(text: String): Double {
        if (text.isEmpty()) return PROSE
        var devanagari = 0
        var digits = 0
        var symbols = 0
        for (c in text) {
            when {
                c.code in 0x0900..0x097F -> devanagari++
                c.isDigit() -> digits++
                !c.isLetter() && !c.isWhitespace() -> symbols++
            }
        }
        val n = text.length.toDouble()
        return when {
            devanagari / n > 0.10 -> DEVANAGARI
            // Bills, receipts and identifiers: many digits, or many separators and signs between short words.
            digits / n > 0.12 || (digits + symbols) / n > 0.25 -> NUMERIC
            else -> PROSE
        }
    }

    fun tokens(text: String): Int = ceil(text.length / charsPerToken(text)).toInt()

    /** The most characters of text like [sample] that fit in [tokens] tokens. */
    fun charsFor(sample: String, tokens: Int): Int = (tokens * charsPerToken(sample)).toInt().coerceAtLeast(1)
}

/**
 * Splits text into chunks that each fit the search model: at most [maxTokens] estimated tokens, counting the
 * [prefixTokens] that are added to a chunk when it is embedded (the item's title). Nothing is repeated from one chunk
 * to the next: the earlier chunker prepended the tail of the previous chunk, which pushed new text past the limit and
 * embedded the same words twice. Splits at paragraph, line, sentence and word boundaries, in that order of preference,
 * and cuts a run of text without any of them by size.
 */
class TokenBudgetChunker(
    private val maxTokens: Int = DEFAULT_MAX_TOKENS,
    private val prefixTokens: Int = DEFAULT_PREFIX_TOKENS,
) {

    private val budget get() = (maxTokens - prefixTokens).coerceAtLeast(MIN_BUDGET)

    private val separators = listOf("\n\n", "\n", ". ", "! ", "? ", "; ", ", ", " ")

    fun split(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val cleaned = text.replace("\r\n", "\n").replace("\r", "\n").trim()
        return pieces(cleaned, separators).map { it.trim() }.filter { it.isNotBlank() }
    }

    private fun fits(text: String) = TokenEstimate.tokens(text) <= budget

    private fun pieces(text: String, seps: List<String>): List<String> {
        if (fits(text)) return listOf(text)
        if (seps.isEmpty()) return bySize(text)
        val sep = seps.first()
        val rest = seps.drop(1)
        val parts = text.split(sep)
        if (parts.size == 1) return pieces(text, rest)
        val out = ArrayList<String>()
        val current = StringBuilder()
        for (part in parts) {
            val joined = if (current.isEmpty()) part else current.toString() + sep + part
            if (fits(joined)) {
                current.clear()
                current.append(joined)
            } else {
                if (current.isNotEmpty()) out.add(current.toString())
                current.clear()
                // A part that is too long by itself is split at the next, finer boundary.
                if (fits(part)) current.append(part) else out.addAll(pieces(part, rest))
            }
        }
        if (current.isNotEmpty()) out.add(current.toString())
        return out
    }

    /** Cuts a run of text with no boundary in it, never between the halves of a surrogate pair. */
    private fun bySize(text: String): List<String> {
        val size = TokenEstimate.charsFor(text, budget)
        val out = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + size, text.length)
            if (end < text.length && end - start > 1 && Character.isHighSurrogate(text[end - 1])) end--
            out.add(text.substring(start, end))
            start = end
        }
        return out
    }

    companion object {
        /** Under the model's 512, with room for the two tokens it adds and for estimates that are a little low. */
        const val DEFAULT_MAX_TOKENS = 450

        /** The title that is put in front of a chunk when it is embedded. */
        const val DEFAULT_PREFIX_TOKENS = 20

        private const val MIN_BUDGET = 40
    }
}
