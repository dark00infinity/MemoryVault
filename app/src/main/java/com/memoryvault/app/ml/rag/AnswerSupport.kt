package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.text.KeywordWeighting
import com.memoryvault.app.core.common.text.WordTokenizer
import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.model.SavedListing
import java.text.BreakIterator
import java.util.Locale

/** What is needed to answer one question: the prompt for the model and the material behind it. */
data class AnswerRequest(
    val prompt: String,
    val question: String = "",
    val chunks: List<Chunk> = emptyList(),
    /** When set, the answer is the list itself and the language model is not used. */
    val listing: SavedListing? = null,
)

/**
 * Recognises the agreed "no answer" signal in streamed model output without comparing natural
 * language: the prompt tells the model to reply with [NO_ANSWER_MARKER] when the context does not
 * contain the answer, and the app shows its own localized message instead. Output is held back
 * only while it could still turn out to be the marker, then released unchanged if it is not.
 */
class NoAnswerDetector(private val marker: String = NO_ANSWER_MARKER) {

    private val held = StringBuilder()
    private var decided = false

    /** True once the model has replied with the marker. */
    var matched = false
        private set

    /** The text that may be shown now for this piece of model output. */
    fun accept(token: String): String {
        if (decided) return if (matched) "" else token
        held.append(token)
        val text = held.toString().trimStart()
        return when {
            text.isEmpty() -> ""
            text.startsWith(marker) -> {
                matched = true
                decided = true
                held.clear()
                ""
            }
            marker.startsWith(text) -> "" // could still become the marker
            else -> {
                decided = true
                val release = held.toString()
                held.clear()
                release
            }
        }
    }

    /** Anything still held back when the model finishes (a reply that stopped part-way through). */
    fun finish(): String {
        if (decided) return ""
        decided = true
        val release = held.toString()
        held.clear()
        return release
    }

    companion object {
        const val NO_ANSWER_MARKER = "NO_ANSWER"
    }
}

/**
 * Answers from the retrieved text alone, for phones where the language model cannot run: picks
 * the sentence that best covers the question. Word importance comes from the retrieved text itself
 * (rare words count more), so there is no word list and it works in any language. A question word
 * that appears nowhere counts as important, so a question about something that is not there finds
 * nothing instead of the closest unrelated sentence.
 */
object ExtractiveAnswerer {

    /** Share of the question's importance a sentence must cover to be offered as an answer. */
    const val MIN_COVERAGE = 0.4

    fun bestSentence(question: String, chunks: List<Chunk>): String? {
        val questionWords = WordTokenizer.words(question).map { it.text }.distinct()
        if (questionWords.isEmpty()) return null
        val sentences = chunks.flatMap { splitSentences(it.text) }
        if (sentences.isEmpty()) return null

        val wordSets = sentences.map { sentence -> WordTokenizer.words(sentence).map { it.text }.toSet() }
        val total = sentences.size
        val weights = questionWords.associateWith { word ->
            val frequency = wordSets.count { word in it }
            KeywordWeighting.weight(frequency, total)
        }
        val totalWeight = weights.values.sum()
        if (totalWeight <= 0) return null

        var best: String? = null
        var bestCoverage = 0.0
        for ((index, sentence) in sentences.withIndex()) {
            val covered = questionWords.filter { it in wordSets[index] }.sumOf { weights.getValue(it) }
            val coverage = covered / totalWeight
            if (coverage > bestCoverage) {
                bestCoverage = coverage
                best = sentence
            }
        }
        return best.takeIf { bestCoverage >= MIN_COVERAGE }
    }

    /** Sentences of [text]; line breaks also end a sentence, as in recognised or tabular text. */
    private fun splitSentences(text: String): List<String> {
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
