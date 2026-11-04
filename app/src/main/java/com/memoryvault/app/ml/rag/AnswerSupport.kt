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
    /** True when the question asks for several items: each retrieved item is judged on its own and the matches are listed. */
    val several: Boolean = false,
    /** The name of each retrieved item by id, for listing them. */
    val itemNames: Map<String, String> = emptyMap(),
    /** True when the retrieved items were already picked for falling in the period the question names. */
    val datesChecked: Boolean = false,
    /** The question's informative words (picked from the saved text), used to find the passage that answers it without a model. */
    val focusWords: List<String> = emptyList(),
    /**
     * The saved text the answer may quote (see PromptBuilder.buildEvidence). When empty, it is cut out of [prompt]
     * (see AnswerVerifier.evidenceIn), so values from the instructions never count as support.
     */
    val evidence: String = "",
    /** When set, the answer is written through value pointers (see LlmService.pointerAnswer); null in the app by default. */
    val pointers: com.memoryvault.app.core.domain.model.PointerPrompt? = null,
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

    /** Words of a passage shown to the user when no model can write an answer. */
    const val PASSAGE_WORDS = 45

    /**
     * The stretch of retrieved text that holds the most of the question's informative words, for phones where the model
     * is not installed. Text read from screenshots has no sentences (a price sits several lines away from the name of the
     * thing), so this looks at a window of words instead. At least two of the words must be in the window when the
     * question has two or more, so a question about something that is not saved still finds nothing.
     */
    fun bestPassage(focusWords: List<String>, chunks: List<Chunk>): String? {
        val focus = focusWords.map { it.lowercase(Locale.ROOT) }.distinct()
        if (focus.isEmpty()) return null
        val needed = minOf(2, focus.size)
        val tokenised = chunks.map { WordTokenizer.words(it.text) }
        // A word found in few of the retrieved chunks says more about where the answer is than one found in all of them.
        val weight = focus.associateWith { word -> 1.0 / tokenised.count { words -> words.any { it.text == word } }.coerceAtLeast(1) }
        var best: String? = null
        var bestScore = 0.0
        var bestCount = 0
        for ((index, chunk) in chunks.withIndex()) {
            val words = tokenised[index]
            for (from in words.indices) {
                val to = minOf(words.size, from + PASSAGE_WORDS)
                val matched = (from until to).map { words[it].text }.filter { it in focus }.toSet()
                // Most of the asked words first; among equals, the window with the rarer ones.
                val score = matched.size + matched.sumOf { weight.getValue(it) } / (focus.size + 1)
                if (score > bestScore + 1e-9) {
                    bestScore = score
                    bestCount = matched.size
                    val text = chunk.text.substring(words[from].start, words[to - 1].end).replace(Regex("\\s+"), " ")
                    best = (if (from > 0) "… " else "") + text + (if (to < words.size) " …" else "")
                }
            }
        }
        return best.takeIf { bestCount >= needed }
    }

    fun bestSentence(question: String, chunks: List<Chunk>): String? {
        val questionWords = WordTokenizer.words(question).map { it.text }.distinct()
        if (questionWords.isEmpty()) return null
        val sentences = chunks.flatMap { SentenceSplitter.split(it.text) }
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
}
