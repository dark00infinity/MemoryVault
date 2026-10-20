package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.text.WordTokenizer

/**
 * Suggests words a saved item that answers a question might contain, for questions that share no
 * words with it ("where am I flying to" and a document that says "flight" and "boarding").
 * Returns nothing when no suggestion is available.
 */
interface QueryExpander {
    suspend fun expand(question: String): List<String>

    /**
     * Whether a question about a period of time asks only for the list of what was saved then
     * ("what did I save last week"), as opposed to something specific ("which movie did I watch
     * last week"). Without a model there is no way to tell, and a list is the safe reading.
     */
    suspend fun asksOnlyForList(question: String): Boolean = true

    /**
     * Whether a question asks for several items ("which bills are due this week", "list my policies") rather than one fact
     * ("what is my wifi password"). Without a model there is no way to tell, and one fact is the safe reading.
     */
    suspend fun asksForSeveral(question: String): Boolean = false
}

/** Used where no language model is available. */
object NoQueryExpansion : QueryExpander {
    override suspend fun expand(question: String): List<String> = emptyList()
}

/** Turns the model's reply to an expansion request into a short list of distinct words. */
object ExpansionParser {

    const val MAX_WORDS = 12

    /**
     * Words of [reply] that are not already in [question], lower case, without repeats. A reply that
     * is the no-answer marker, or that is far too long to be a list of words, gives nothing.
     */
    fun words(reply: String, question: String): List<String> {
        val trimmed = reply.trim()
        if (trimmed.isEmpty() || trimmed.startsWith(NoAnswerDetector.NO_ANSWER_MARKER)) return emptyList()
        if (trimmed.length > MAX_REPLY_CHARACTERS) return emptyList()
        val asked = WordTokenizer.words(question).map { it.text }.toSet()
        return WordTokenizer.words(trimmed)
            .map { it.text }
            .filter { it !in asked && it.length > 1 }
            .distinct()
            .take(MAX_WORDS)
    }

    private const val MAX_REPLY_CHARACTERS = 400
}
