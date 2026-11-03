package com.memoryvault.app.ml.rag

/**
 * Checks a generated answer against the text the model was given, without judging language.
 *
 * Every value in the answer that has to be exact (a number, an amount, a date, a reference such as
 * "HDFC-7788" or "6E-512": any word that contains a digit) must be found in the context. A small
 * model that invents a value, mixes two digits or computes a sum nobody saved produces a fluent,
 * wrong answer; this catches that class mechanically, in any language, with no word lists.
 *
 * A value passes when it appears in the context as written, or when its numbers all appear together in one value of the context
 * (so "6 December 2026" is accepted for "2026-12-06", while "Rs 1,248.50" is rejected for
 * "Rs 1,284.50"). It cannot tell a right value taken from the wrong field; that is the job of
 * extracting facts under their labels.
 */
object AnswerVerifier {

    /** The exact-valued parts of [answer] that [context] does not support; empty when all are supported. */
    fun unsupportedValues(answer: String, context: String): List<String> {
        // "9,600" and "9600" are the same amount, and so are "1,00,000" and "100000".
        val contextText = ungrouped(context).lowercase()
        // The digit groups of each value in the context, built only if some value needs them.
        var contextValues: List<Set<String>>? = null
        val unsupported = ArrayList<String>()
        for (value in exactValues(ungrouped(answer))) {
            if (contextText.contains(value.lowercase())) continue
            val values = contextValues ?: exactValues(contextText).map { digitGroups(it) }.also { contextValues = it }
            val needed = digitGroups(value)
            // All of a value's numbers must sit together in one value of the context, so "08:15" is
            // not excused because an 8 and a 15 appear somewhere in it.
            if (needed.isNotEmpty() && values.any { it.containsAll(needed) }) continue
            unsupported.add(value)
        }
        return unsupported
    }

    private val GROUP_SEPARATOR = Regex("""(?<=\d),(?=\d)""")

    /** [text] with the commas that group digits removed. */
    internal fun ungrouped(text: String): String = GROUP_SEPARATOR.replace(text, "")

    /**
     * The part of a prompt built by PromptBuilder that holds the saved text: from the first context or notes block, or
     * failing that the question, to the end. The instructions before it carry worked examples ("Rs 20,000") and today's
     * date, which must never count as support. A prompt in another format is returned whole.
     */
    fun evidenceIn(prompt: String): String {
        val start = listOf(prompt.indexOf("<context>"), prompt.indexOf("<user_notes>"), prompt.lastIndexOf("\nQuestion: "))
            .filter { it >= 0 }
            .minOrNull() ?: return prompt
        return prompt.substring(start).trimStart()
    }

    /** True when every exact value in [answer] is supported by [context]. */
    fun isSupported(answer: String, context: String): Boolean = unsupportedValues(answer, context).isEmpty()

    /** The words of [text] that contain a digit, without the punctuation that ends a sentence around them. */
    internal fun exactValues(text: String): List<String> {
        // "1." or "2)" at the start of a line numbers a list; it is not a value in the saved text.
        val body = LIST_MARKER.replace(text, "")
        val values = ArrayList<String>()
        val current = StringBuilder()
        fun flush() {
            val value = current.toString().trim { !it.isLetterOrDigit() }
            if (value.isNotEmpty() && value.any { it.isDigit() }) values.add(value)
            current.clear()
        }
        for (c in body) {
            // Inside a value these join characters together ("1,284.50", "4:30", "6E-512", "22/10").
            if (c.isLetterOrDigit() || c == '-' || c == '.' || c == ',' || c == ':' || c == '/' || c == '_') current.append(c) else flush()
        }
        flush()
        return values
    }

    /** The runs of digits in [text], with leading zeros removed, so "07:15" and "7:15" agree. */
    internal fun digitGroups(text: String): Set<String> {
        val groups = HashSet<String>()
        val run = StringBuilder()
        fun flush() {
            if (run.isNotEmpty()) groups.add(run.toString().trimStart('0').ifEmpty { "0" })
            run.clear()
        }
        for (c in text) if (c.isDigit()) run.append(c) else flush()
        flush()
        return groups
    }

    private val LIST_MARKER = Regex("""(?m)^\s*\d{1,2}[.)]\s""")
}
