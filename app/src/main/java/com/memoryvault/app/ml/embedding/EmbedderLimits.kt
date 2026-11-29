package com.memoryvault.app.ml.embedding

/**
 * The search model accepts at most 512 tokens and *rejects* anything longer ("Input text is too long: 1313 tokens ...
 * max_seq_len_ (512) is required"); it does not cut the text. This turns such a rejection into the length of text that
 * should fit, so a long chunk can be embedded from its beginning instead of not at all.
 */
object EmbedderLimits {

    /** The model's limit in tokens, including the two the model adds itself. */
    const val MAX_TOKENS = 512

    /** Aim below the limit: the characters-per-token ratio of the cut text differs a little from that of the whole. */
    private const val TARGET_TOKENS = 470

    /** Fewer characters than this is never asked for: a text this short that is still rejected is something else. */
    private const val MIN_CHARS = 40

    private val TOO_LONG = Regex("""Input text is too long: (\d+) tokens""")

    /** The number of tokens the model counted in a rejected text, or null when [message] is not that rejection. */
    fun rejectedTokens(message: String?): Int? =
        message?.let { TOO_LONG.find(it)?.groupValues?.get(1)?.toIntOrNull() }

    /**
     * How many characters of [text] to try next after the model counted [tokens] in it: the same share of the text as
     * the target is of the count, never longer than the text and never zero.
     */
    fun charsToKeep(text: String, tokens: Int): Int {
        if (tokens <= 0 || text.isEmpty()) return text.length
        val share = TARGET_TOKENS.toDouble() / tokens
        return (text.length * share).toInt().coerceIn(minOf(MIN_CHARS, text.length), text.length)
    }
}
