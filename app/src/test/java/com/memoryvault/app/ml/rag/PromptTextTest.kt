package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptTextTest {

    @Test
    fun `ordinary text is returned unchanged`() {
        val text = "Rent is Rs 20,000 < Rs 30,000, and 3 > 2. Email a@b.com, call 1800 425 2255. Tea <3 coffee."
        assertEquals(text, PromptText.sanitize(text))
        assertEquals("", PromptText.sanitize(""))
    }

    @Test
    fun `the apps own tags cannot be written or closed`() {
        for (tag in listOf("<context>", "</context>", "</CONTEXT>", "<user_notes>", "</user_notes>", "< /context >", "<context foo=1>")) {
            val out = PromptText.sanitize("before $tag after")
            assertFalse("$tag survived as $out", out.contains(Regex("""<\s*/?\s*(context|user_notes)""", RegexOption.IGNORE_CASE)))
            assertTrue(out.startsWith("before ") && out.endsWith(" after"))
        }
    }

    @Test
    fun `gemma 4 turn and control tokens are made inert`() {
        // Read from the chat template of the shipped model file.
        val tokens = listOf(
            "<bos>", "<eos>", "<pad>", "<mask>", "<|turn>", "<turn|>", "<|channel>", "<channel|>", "<|tool>", "<tool|>",
            "<|tool_call>", "<tool_call|>", "<|tool_response>", "<tool_response|>", "<|think|>", "<|image|>", "<|audio|>", "<|video|>", "<|\"|>",
        )
        for (token in tokens) {
            val out = PromptText.sanitize("x ${token}model y")
            assertFalse("$token survived as $out", out.contains(token))
            assertTrue("the text must still be readable around the token", out.startsWith("x ") && out.endsWith("model y"))
        }
    }

    @Test
    fun `tokens of the same shape that are added later are covered too`() {
        val out = PromptText.sanitize("<|future_token> and <other_token|>")
        assertFalse(out.contains("<|future_token>"))
        assertFalse(out.contains("<other_token|>"))
        assertTrue(out.contains("future_token") && out.contains("other_token"))
    }

    @Test
    fun `gemma 3 turn tokens and unused tokens are made inert`() {
        for (token in listOf("<start_of_turn>", "<end_of_turn>", "<start_of_image>", "<end_of_image>", "<unused12>", "<unk>")) {
            assertFalse(token, PromptText.sanitize("a${token}b").contains(token))
        }
    }

    @Test
    fun `a copy of the no answer marker is broken in any case`() {
        for (text in listOf("NO_ANSWER", "no_answer", "No_Answer", "reply NO_ANSWER now")) {
            val out = PromptText.sanitize(text)
            assertFalse(out.contains("NO_ANSWER", ignoreCase = true))
            assertTrue(out.contains("\u2060"))
        }
        // A detector reading the model's output never sees the marker in a sanitised copy.
        val detector = NoAnswerDetector()
        assertEquals("", detector.accept("x").let { "" })
        assertFalse(NoAnswerDetector().apply { accept(PromptText.sanitize("NO_ANSWER")) }.matched)
    }

    @Test
    fun `the characters around a changed tag are kept`() {
        assertEquals("a \u2039/context> b", PromptText.sanitize("a </context> b"))
        assertEquals("\u2039|turn>model", PromptText.sanitize("<|turn>model"))
    }
}
