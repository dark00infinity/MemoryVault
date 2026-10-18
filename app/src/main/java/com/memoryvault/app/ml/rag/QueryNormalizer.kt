package com.memoryvault.app.ml.rag

/**
 * Makes a typed question look like an ordinary one before it is searched. A question typed in
 * capitals ("WHAT IS MY PASSPORT NUMBER???") is embedded differently from the same words in lower
 * case and finds the saved text less well, and repeated punctuation adds noise; neither changes
 * what was asked. Scripts without letter case are untouched, and a question that merely contains a
 * capitalised name or an abbreviation keeps its capitals.
 */
object QueryNormalizer {

    /** At least this share of the cased letters must be capitals for the question to count as shouted. */
    const val SHOUTED_SHARE = 0.7

    private val REPEATED_PUNCTUATION = Regex("""([?!.,;:])\1+""")
    private val SPACES = Regex("""\s+""")

    fun normalize(question: String): String {
        var text = SPACES.replace(question.trim(), " ")
        text = REPEATED_PUNCTUATION.replace(text) { it.groupValues[1] }
        val upper = text.count { it.isUpperCase() }
        val lower = text.count { it.isLowerCase() }
        // Fewer than three cased letters is too little to tell ("AI", "UPI").
        // Letters of scripts without case ("पासपोर्ट", "護照") say the question is not written in capitals.
        val uncased = text.count { it.isLetter() && !it.isUpperCase() && !it.isLowerCase() }
        if (upper + lower >= 3 && upper >= SHOUTED_SHARE * (upper + lower) && uncased < upper + lower) {
            text = text.lowercase()
        }
        return text
    }
}
