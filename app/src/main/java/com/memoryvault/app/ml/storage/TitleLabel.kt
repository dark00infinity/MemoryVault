package com.memoryvault.app.ml.storage

import java.util.Locale

/**
 * The part of an item's name worth embedding with its text. File names are often descriptive
 * ("flight_ticket", "doctor appointment") and sometimes noise ("IMG_2041"). Names are cut at
 * anything that is not a letter, digit or vowel sign (so underscores and hyphens separate words),
 * and only words made purely of letters are kept: a word with a digit in it is a code or a camera
 * counter, not a topic.
 */
object TitleLabel {

    fun of(title: String): String {
        val words = ArrayList<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotEmpty()) {
                val word = current.toString()
                if (word.all { isLetterOrMark(it) }) words.add(word.lowercase(Locale.ROOT))
                current.clear()
            }
        }
        for (c in title) {
            if (Character.isLetterOrDigit(c) || isMark(c)) current.append(c) else flush()
        }
        flush()
        return words.joinToString(" ")
    }

    private fun isMark(c: Char): Boolean = when (Character.getType(c).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }

    private fun isLetterOrMark(c: Char): Boolean = c.isLetter() || isMark(c)
}
