package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk

/**
 * Picks, from the retrieved text, the lines that contain the answer, by asking the model for line
 * numbers only and asking more than once with the lines in a different order.
 *
 * A small model asked to write an answer must also decide whether the text answers the question,
 * and it often decides wrongly (it answers from a related item, or refuses an answerable question).
 * Choosing among numbered lines is a much smaller job whose output is one or two digits, so it
 * cannot drift from a format. Asking again with the lines reversed or rotated turns the model's
 * habit of favouring a position into a check: a line is trusted only when most of the asks pick it.
 * When they do not agree, nothing is selected and the caller says it could not tell, which is how
 * a wrong answer drawn from a related item is avoided. There is no word list and no language rule:
 * the digits are the only thing read from the model's reply.
 */
class EvidenceSelector(
    private val complete: suspend (prompt: String, maxTokens: Int) -> String?,
) {

    /** One sentence of the retrieved text, with where it came from. */
    data class Line(val chunk: Chunk, val sourceName: String, val text: String)

    /**
     * [lines] are the selected sentences, in the order of the retrieved text. [abstained] is true when no
     * line won; [votes] holds, for each ask, the positions it chose (empty when it chose none, null when the call failed).
     */
    class Selection(val lines: List<Line>, val abstained: Boolean, val votes: List<Set<Int>?>)

    suspend fun select(question: String, chunks: List<Chunk>, sourceNames: Map<String, String>): Selection {
        val candidates = chunks.flatMap { chunk ->
            SentenceSplitter.split(chunk.text).map { Line(chunk, sourceNames[chunk.fileId] ?: "Document", it) }
        }.take(MAX_LINES)
        if (candidates.isEmpty()) return Selection(emptyList(), abstained = true, votes = emptyList())

        val orders = listOf(
            candidates.indices.toList(),
            candidates.indices.reversed().toList(),
            candidates.indices.map { (it + candidates.size / 2) % candidates.size },
        )
        val votes = ArrayList<Set<Int>?>()
        votes.add(ask(question, candidates, orders[0]))
        votes.add(ask(question, candidates, orders[1]))
        // The first two asks decide when they agree; a third breaks a disagreement.
        if (votes[0] != votes[1] || votes.any { it == null }) votes.add(ask(question, candidates, orders[2]))

        val counted = votes.filterNotNull()
        val needed = if (counted.size <= 2) counted.size else 2
        val winners = candidates.indices.filter { position -> counted.count { position in it } >= needed && needed > 0 }
        return Selection(winners.map { candidates[it] }, abstained = winners.isEmpty(), votes = votes)
    }

    /** The positions in [candidates] chosen when they are shown in [order]; empty for "none", null when the call failed. */
    private suspend fun ask(question: String, candidates: List<Line>, order: List<Int>): Set<Int>? {
        val prompt = buildString {
            append("Lines from the user's saved items are numbered below. Pick the lines that contain the answer to the question. ")
            append("Reply with only the line numbers separated by commas, or 0 if no line contains the answer. ")
            append("A line about a related but different thing is not an answer.\n\n")
            order.forEachIndexed { shown, position ->
                append("[${shown + 1}] (${candidates[position].sourceName}) ${candidates[position].text}\n")
            }
            append("\nQuestion: ").append(question.trim()).append("\nLine numbers:")
        }
        val reply = complete(prompt, REPLY_TOKENS) ?: return null
        return NUMBER.findAll(reply).map { it.value.toInt() }
            .filter { it in 1..order.size }
            .map { order[it - 1] }
            .toSet()
    }

    private companion object {
        const val MAX_LINES = 14
        const val REPLY_TOKENS = 12
        val NUMBER = Regex("""\d+""")
    }
}
