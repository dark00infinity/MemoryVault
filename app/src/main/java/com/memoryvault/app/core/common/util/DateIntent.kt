package com.memoryvault.app.core.common.util

/**
 * Tells apart two uses of a date in a question:
 * "what did I upload yesterday" asks about WHEN something was saved, so only items saved then
 * are relevant; "is my bill due today" merely mentions a date inside the content, so items from
 * any day can still be the answer.
 */
object DateIntent {

    private val SAVE_WORDS = Regex(
        "\\b(sav(?:e|ed|ing)|upload(?:ed|ing|s)?|add(?:ed|ing)|stor(?:e|ed|ing)|captur(?:e|ed|ing)|" +
            "import(?:ed|ing)|screenshots?|took|taken)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun asksWhenSaved(question: String): Boolean = SAVE_WORDS.containsMatchIn(question)
}
