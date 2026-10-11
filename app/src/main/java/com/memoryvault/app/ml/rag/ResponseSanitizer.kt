package com.memoryvault.app.ml.rag

/**
 * Cleans streamed model output for display: removes markdown asterisks and turns em dashes into hyphens, and capitalizes the first letter.
 * Stateful because tokens arrive in pieces; use one instance per answer.
 */
class ResponseSanitizer {
    private var atLineStart = true
    private var capitalized = false

    fun clean(token: String): String {
        val out = StringBuilder(token.length)
        for ((i, c) in token.withIndex()) {
            when (c) {
                '*' -> if (atLineStart && token.getOrNull(i + 1) == ' ') {
                    out.append('-') // "* item" bullet
                    atLineStart = false
                }
                '\u2014' -> out.append('-')
                else -> {
                    // Small models sometimes start with a lowercase letter ("you saved ...").
                    val shown = if (!capitalized && c.isLetter()) c.uppercaseChar().also { capitalized = true } else c
                    out.append(shown)
                    atLineStart = c == '\n' || (atLineStart && c == ' ')
                }
            }
        }
        return out.toString()
    }
}
