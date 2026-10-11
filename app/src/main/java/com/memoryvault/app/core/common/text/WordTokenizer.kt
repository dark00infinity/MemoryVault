package com.memoryvault.app.core.common.text

import java.text.BreakIterator
import java.util.Locale

/** A word found in a text, with its position so callers can cut it out of the original. */
data class Word(val text: String, val start: Int, val end: Int)

/**
 * Splits text into words using the platform's Unicode word-boundary rules (the same ICU data
 * the system uses), so it works for any script rather than for English only.
 * Apostrophes split a word ("yesterday's" gives "yesterday" and "s") because they join words in
 * many languages without being part of either. Words are lower-cased.
 */
object WordTokenizer {

    fun words(text: String, locale: Locale = Locale.ROOT): List<Word> {
        if (text.isEmpty()) return emptyList()
        val iterator = BreakIterator.getWordInstance(locale)
        iterator.setText(text)
        val words = ArrayList<Word>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            addSegment(text, start, end, words)
            start = end
            end = iterator.next()
        }
        return words
    }

    private fun addSegment(text: String, start: Int, end: Int, out: MutableList<Word>) {
        var partStart = start
        for (i in start..end) {
            val atEnd = i == end
            if (atEnd || isApostrophe(text[i])) {
                if (i > partStart) addIfWord(text, partStart, i, out)
                partStart = i + 1
            }
        }
    }

    private fun addIfWord(text: String, start: Int, end: Int, out: MutableList<Word>) {
        val piece = text.substring(start, end)
        if (piece.none { Character.isLetterOrDigit(it) }) return
        out.add(Word(piece.lowercase(Locale.ROOT), start, end))
    }

    private fun isApostrophe(c: Char): Boolean = c == '\'' || c == '’' || c == 'ʼ' || c == '`'
}
