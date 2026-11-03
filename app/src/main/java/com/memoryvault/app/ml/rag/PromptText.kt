package com.memoryvault.app.ml.rag

/**
 * Makes text from the person's saved items, file names, notes and typed question safe to place inside the prompt.
 *
 * Saved text is untrusted data: a screenshot of a message, a downloaded PDF or a shared note can contain anything. In
 * a prompt it must not be able to (1) close the block it sits in and write instructions outside it (`</context>`),
 * (2) look like the model's own turn structure (`<|turn>model`, `<start_of_turn>`), or (3) contain the agreed
 * no-answer marker, which would make a stray copy of it look like the model's reply.
 *
 * Nothing is removed: the characters are changed so that the text still reads the same to a person and to the model
 * but is no longer the token or the tag. `<` becomes the look-alike `‹` inside a matched tag, and the marker gets an
 * invisible word joiner. The Gemma 4 tokens below were read from the chat template shipped in the model file
 * (tokenizer.chat_template of gemma-4-E2B-it); the Gemma 3 forms are kept because older model files may still be on a phone.
 */
object PromptText {

    /** The tags this app puts around the data in the prompt. */
    private const val APP_TAGS = """<\s*/?\s*(?:context|user_notes)\b[^<>]*>"""

    /** Gemma 4 turn, channel, tool and media tokens look like `<|name>` or `<name|>`; matching the shape also covers tokens added later. */
    private const val GEMMA_4_SHAPE = """<\|[^<>\n]{1,32}>|<[^<>\n]{1,32}\|>"""

    /** The plain special tokens of Gemma 3 and Gemma 4. */
    private const val PLAIN_TOKENS = """<(?:bos|eos|pad|unk|mask|start_of_turn|end_of_turn|start_of_image|end_of_image|unused\d+)>"""

    private val STRUCTURE = Regex("$APP_TAGS|$GEMMA_4_SHAPE|$PLAIN_TOKENS", RegexOption.IGNORE_CASE)

    private val MARKER = Regex(Regex.escape(NoAnswerDetector.NO_ANSWER_MARKER), RegexOption.IGNORE_CASE)

    private const val WORD_JOINER = "⁠"

    /** [text] with every tag, special token and copy of the no-answer marker made inert. */
    fun sanitize(text: String): String {
        if (text.isEmpty()) return text
        val tags = if ('<' in text) STRUCTURE.replace(text) { it.value.replace('<', '‹') } else text
        return MARKER.replace(tags) { it.value.substring(0, 2) + WORD_JOINER + it.value.substring(2) }
    }
}
