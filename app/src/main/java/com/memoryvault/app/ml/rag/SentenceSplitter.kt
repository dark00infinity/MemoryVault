package com.memoryvault.app.ml.rag

import java.text.BreakIterator
import java.util.Locale

/** Splits text into sentences; a line break also ends a sentence, as in recognised or tabular text. */
object SentenceSplitter {

    fun split(text: String): List<String> {
        val result = ArrayList<String>()
        for (line in text.lineSequence()) {
            val iterator = BreakIterator.getSentenceInstance(Locale.ROOT)
            iterator.setText(line)
            var start = iterator.first()
            var end = iterator.next()
            while (end != BreakIterator.DONE) {
                val sentence = line.substring(start, end).trim()
                if (sentence.any { Character.isLetterOrDigit(it) }) result.add(sentence)
                start = end
                end = iterator.next()
            }
        }
        return result
    }
}
