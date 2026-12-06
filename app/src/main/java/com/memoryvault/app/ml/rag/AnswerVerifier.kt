package com.memoryvault.app.ml.rag

import java.util.Collections

/**
 * Checks a generated answer against the text the model was given, without judging language.
 *
 * Every value in the answer that has to be exact (a number, an amount, a date, a reference such as
 * "HDFC-7788" or "6E-512": any word that contains a digit) must be found in the context. A small
 * model that invents a value, mixes two digits or computes a sum nobody saved produces a fluent,
 * wrong answer; this catches that class mechanically, in any language, with no word lists.
 *
 * A value passes when it appears in the context as written, without cutting a number there in two ("284" is not found in
 * "1284"), or when its numbers appear next to each other and in the same order in one value of the context ("7:15" for
 * "07:15"; "12/10" is not "10/12"). A whole date may also be written the other way round ("06-12-2026" for "2026-12-06").
 *
 * Letters are treated by what they do. A number followed by a word ("1st", "7:15am", "5MB") or after a short currency
 * ("Rs.500") is a number written another way, so its numbers decide. Anything else with a letter in it is a reference
 * ("HDFC-7788", "14A"), where changed letters are a different reference, so it must appear as written.
 * So "Rs 1,248.50" is rejected for "Rs 1,284.50". It cannot tell a right value taken from the wrong field; that is the job of
 * extracting facts under their labels.
 */
object AnswerVerifier {

    /** The exact-valued parts of [answer] that [context] does not support; empty when all are supported. */
    fun unsupportedValues(answer: String, context: String): List<String> {
        // "9,600" and "9600" are the same amount, and so are "1,00,000" and "100000".
        val contextText = ungrouped(context).lowercase()
        // The digit groups of each value in the context, built only if some value needs them.
        var contextValues: List<List<String>>? = null
        val unsupported = ArrayList<String>()
        for (value in exactValues(ungrouped(answer))) {
            if (containsWhole(contextText, value.lowercase())) continue
            // Digits alone cannot validate a reference: AB-123 and CD-123 are different values.
            val number = if (value.any { it.isLetter() }) numberOf(value) else value
            if (number == null) {
                unsupported.add(value)
                continue
            }
            val values = contextValues ?: exactValues(contextText).map { digitGroups(it) }.also { contextValues = it }
            val needed = digitGroups(number)
            // All of a value's numbers must sit together in one value of the context, so "08:15" is
            // not excused because an 8 and a 15 appear somewhere in it.
            if (needed.isNotEmpty() && values.any { inOrder(it, needed) }) continue
            unsupported.add(value)
        }
        return unsupported
    }

    /**
     * The number inside a value that has letters in it, when that is all the letters add to it: a number followed by a word
     * of two letters or more ("1st", "10th", "7:15am", "5MB") or a short currency before a point ("Rs.500"). Null for
     * anything else, which is a reference.
     */
    internal fun numberOf(value: String): String? {
        val firstLetter = value.indexOfFirst { it.isLetter() }
        if (firstLetter < 0) return value
        if (firstLetter == 0 || value[firstLetter - 1] == '.') {
            // "Rs.500": one to four letters, a point, then the number.
            val dot = value.indexOf('.')
            if (dot in 1..4 && value.substring(0, dot).all { it.isLetter() } && value.getOrNull(dot + 1)?.isDigit() == true) return value.substring(dot + 1)
            return null
        }
        val tail = value.substring(firstLetter)
        val head = value.substring(0, firstLetter)
        return if (tail.length >= 2 && tail.all { it.isLetter() } && head.first().isDigit() && head.all { it.isDigit() || it in ".,:/" }) head else null
    }

    /** Whether [value] occurs in [text] somewhere that does not begin or end in the middle of a run of digits. */
    private fun containsWhole(text: String, value: String): Boolean {
        fun cutsNumber(at: Int) = at > 0 && at < text.length && text[at - 1].isDigit() && text[at].isDigit()
        fun cutsWord(at: Int) = at > 0 && at < text.length && text[at - 1].isLetterOrDigit() && text[at].isLetterOrDigit()
        var start = text.indexOf(value)
        while (start >= 0) {
            val cuts = if (value.any { it.isLetter() }) ::cutsWord else ::cutsNumber
            if (!cuts(start) && !cuts(start + value.length)) return true
            start = text.indexOf(value, start + 1)
        }
        return false
    }

    /** Whether [needed] is an unbroken stretch of [groups], or all of them reversed where that is a date written the other way round. */
    private fun inOrder(groups: List<String>, needed: List<String>): Boolean =
        Collections.indexOfSubList(groups, needed) >= 0 ||
            (needed.size == 3 && (needed.first().length == 4 || needed.last().length == 4) && needed == groups.asReversed())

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
    internal fun digitGroups(text: String): List<String> {
        val groups = ArrayList<String>()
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
