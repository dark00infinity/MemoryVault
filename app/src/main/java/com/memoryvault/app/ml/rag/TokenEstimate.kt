package com.memoryvault.app.ml.rag

/** A rough count of the tokens of a text, for the context budget. */
object TokenEstimate {

    /**
     * Gemma reads every digit as a token of its own: digits count one each, everything else one per three characters.
     * Errs on the high side for prose.
     */
    fun of(text: String): Int {
        val digits = text.count { it.isDigit() }
        return digits + (text.length - digits) / 3
    }
}
