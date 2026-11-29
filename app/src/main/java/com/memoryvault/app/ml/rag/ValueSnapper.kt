package com.memoryvault.app.ml.rag

/**
 * Repairs a number the small model garbled while copying it. On digit-dense text (tables, statements, references) the model
 * often writes a value that is almost the one in the saved text ("Rs 1,18.08" for "1,184.00", "7,5000.000" for "7,500.00"),
 * which [AnswerVerifier] rightly rejects, and the person is told nothing was found although the saved text has the answer.
 *
 * A value of the answer that the saved text does not support is replaced by the value of the saved text that it was most
 * likely meant to be: the closest one by edit distance, within 40% of its length (at most 4 changes), starting with the
 * same two characters, and clearly closer than any other. Nothing is guessed when two values are about equally close, and
 * values of fewer than 3 digits are never touched. The result is checked again by the caller, so only a text whose values
 * are all in the saved text is ever shown. Off by default until it has been measured (LlmService.snapValues).
 */
object ValueSnapper {

    class Result(val text: String, val replacements: List<Pair<String, String>>)

    fun snap(answer: String, evidence: String): Result {
        val candidates = AnswerVerifier.exactValues(evidence).distinct().filter { digitCount(it) >= 3 }
        if (candidates.isEmpty()) return Result(answer, emptyList())
        var text = answer
        val done = ArrayList<Pair<String, String>>()
        for (value in AnswerVerifier.exactValues(answer).distinct()) {
            if (digitCount(value) < 3) continue
            if (AnswerVerifier.unsupportedValues(value, evidence).isEmpty()) continue
            val replacement = closest(value, candidates) ?: continue
            text = text.replace(value, replacement)
            done.add(value to replacement)
        }
        return Result(text, done)
    }

    private fun closest(value: String, candidates: List<String>): String? {
        val plain = AnswerVerifier.ungrouped(value)
        val allowed = minOf(4, maxOf(1, plain.length * 2 / 5))
        val scored = candidates
            .map { it to distance(plain, AnswerVerifier.ungrouped(it)) }
            .filter { (candidate, d) -> d <= allowed && sharedPrefix(plain, AnswerVerifier.ungrouped(candidate)) >= minOf(2, plain.length) }
            .sortedBy { it.second }
        val best = scored.firstOrNull() ?: return null
        // Two values about equally close: it is not clear which one was meant.
        if (scored.size > 1 && scored[1].second - best.second < 2 && AnswerVerifier.ungrouped(scored[1].first) != AnswerVerifier.ungrouped(best.first)) return null
        return best.first
    }

    private fun digitCount(s: String) = s.count { it.isDigit() }

    private fun sharedPrefix(a: String, b: String): Int {
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        return i
    }

    /** Levenshtein distance. */
    internal fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            previous = current
        }
        return previous[b.length]
    }
}
