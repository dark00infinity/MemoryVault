package com.memoryvault.app.core.common.util

/** Turns names supplied by other apps and folders into names that are safe to store. */
object FileNames {

    private const val MAX_EXTENSION = 10

    /** Vowel signs and accents (for example in Hindi or Vietnamese) are marks, not letters, but belong in names. */
    private fun isCombiningMark(c: Char): Boolean = when (Character.getType(c).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }

    /**
     * Letters, digits, spaces and . _ - ( ) are kept, anything else (path separators, control
     * characters, quotes, emoji) becomes "_". Leading and trailing dots and spaces are removed so
     * the result can never be "." or "..", and the name is shortened to at most [maxLength]
     * characters while keeping a short extension. Falls back to [fallback] when nothing is left.
     */
    fun safe(name: String, fallback: String = "file", maxLength: Int = 100): String {
        val cleaned = buildString(name.length) {
            for (c in name) {
                append(if (c.isLetterOrDigit() || isCombiningMark(c) || c in " ._-()") c else '_')
            }
        }.trim(' ', '.')
        if (cleaned.isEmpty() || cleaned.all { it == '_' }) return fallback
        if (cleaned.length <= maxLength) return cleaned

        val dot = cleaned.lastIndexOf('.')
        val hasShortExtension = dot > 0 && cleaned.length - dot <= MAX_EXTENSION + 1
        return if (hasShortExtension) {
            val extension = cleaned.substring(dot)
            cleaned.substring(0, maxLength - extension.length).trimEnd(' ', '.') + extension
        } else {
            cleaned.substring(0, maxLength).trimEnd(' ', '.')
        }
    }
}
