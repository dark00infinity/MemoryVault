package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.text.Word

/**
 * Whether a question asks for the newest or oldest matching item ("my last train booked",
 * "latest electricity bill", "earliest receipt"), ignoring words that belong to an already
 * resolved calendar period ("last week", "last Friday").
 */
object TemporalIntent {

    enum class Order { NONE, LATEST, EARLIEST }

    data class Detection(
        val order: Order,
        val modifierIndices: Set<Int> = emptySet(),
    )

    private val LATEST_WORDS = setOf("last", "latest", "newest", "recent")
    private val EARLIEST_WORDS = setOf("earliest", "oldest")

    fun detect(words: List<Word>, mention: DateResolver.Mention? = null): Detection {
        val dateIndices = if (mention != null) (mention.firstWord..mention.lastWord).toSet() else emptySet()
        for (i in words.indices) {
            if (i in dateIndices) continue
            val text = words[i].text
            if (text == "most" && i + 1 < words.size && (i + 1) !in dateIndices && words[i + 1].text == "recent") {
                return Detection(Order.LATEST, setOf(i, i + 1))
            }
            if (text in LATEST_WORDS) {
                return Detection(Order.LATEST, setOf(i))
            }
            if (text in EARLIEST_WORDS) {
                return Detection(Order.EARLIEST, setOf(i))
            }
        }
        return Detection(Order.NONE)
    }

    /** Removes pure temporal ordering modifiers at [indices] so keyword search focuses on the topic. */
    fun stripModifiers(question: String, words: List<Word>, indices: Set<Int>): String {
        if (indices.isEmpty()) return question
        val out = StringBuilder(question.length)
        var cursor = 0
        words.forEachIndexed { index, word ->
            if (index !in indices) return@forEachIndexed
            out.append(question, cursor, word.start)
            cursor = word.end
        }
        out.append(question, cursor, question.length)
        return out.toString().replace(SPACES, " ").trim()
    }

    /**
     * Distills [words] down to the core subject words for a temporal-superlative query
     * ("let me know my last train booked" -> ["train"]), stripping conversational framing and
     * past-action verbs that would otherwise give rare-word weight to one old ticket over newer ones.
     */
    fun topicWords(words: List<String>): List<String> {
        val core = words.filter { it.lowercase() !in FRAMING_AND_ACTION_WORDS }
        return core.ifEmpty { words }
    }

    private val FRAMING_AND_ACTION_WORDS = setOf(
        "let", "know", "tell", "show", "give", "find", "please", "check", "see", "say",
        "what", "which", "when", "where", "who", "whom", "whose", "how",
        "did", "does", "do", "was", "were", "have", "has", "had", "can", "could", "would", "will",
        "about", "from", "with", "for", "the", "that", "this", "any", "ever", "mine",
        "booked", "booking", "paid", "ordered", "made", "taken", "saved", "uploaded", "added",
        "visited", "watched", "bought", "spent", "used",
    )

    private val SPACES = Regex("""\s+""")
}
