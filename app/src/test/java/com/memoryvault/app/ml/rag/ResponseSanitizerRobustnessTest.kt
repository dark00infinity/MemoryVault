package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponseSanitizerRobustnessTest {

    private fun run(vararg tokens: String): String {
        val s = ResponseSanitizer()
        return tokens.joinToString("") { s.clean(it) }
    }

    @Test
    fun `an empty token is harmless`() {
        assertEquals("", run(""))
        assertEquals("Hello", run("", "Hello", ""))
    }

    @Test
    fun `only asterisks produce nothing`() {
        assertEquals("", run("***", "**", "*"))
    }

    @Test
    fun `plain text is unchanged apart from the first capital`() {
        assertEquals("Amount due: Rs 1,284.50.", run("Amount due: Rs 1,284.50."))
    }

    @Test
    fun `an asterisk in the middle of a word is removed`() {
        assertEquals("Ab", run("a*b"))
    }

    @Test
    fun `bold markers split across many tokens are removed`() {
        assertEquals("Total 5", run("**", "Total", "**", " 5"))
    }

    @Test
    fun `multiplication signs written as asterisks are removed rather than shown`() {
        assertFalse(run("3 * 4 = 12").contains('*'))
    }

    @Test
    fun `an em dash at the start or end is replaced`() {
        assertEquals("-X-", run("—x—"))
    }

    @Test
    fun `en dash and hyphen are left alone`() {
        assertEquals("1–2 A-b", run("1–2 a-b"))
    }

    @Test
    fun `accented first letter is capitalised`() {
        assertEquals("Été", run("été"))
    }

    @Test
    fun `a first character that is not a letter does not use up the capital`() {
        assertEquals("12 Rupees", run("12 rupees"))
    }

    @Test
    fun `leading whitespace tokens do not use up the capital`() {
        assertEquals("  Hello", run("  ", "hello"))
    }

    @Test
    fun `non latin text passes through`() {
        assertEquals("बिजली बिल", run("बिजली बिल"))
    }

    @Test
    fun `emoji pass through`() {
        assertEquals("Done 😀", run("done 😀"))
    }

    @Test
    fun `output never contains an asterisk or em dash for any mix of tokens`() {
        val pieces = listOf("*", "**", "—", " ", "\n", "a", "* ", "\n* ", "text", "——")
        val random = java.util.Random(7)
        repeat(500) {
            val tokens = List(random.nextInt(12)) { pieces[random.nextInt(pieces.size)] }
            val out = run(*tokens.toTypedArray())
            assertTrue("input $tokens gave $out", out.none { it == '*' || it == '—' })
        }
    }

    @Test
    fun `a very long answer is processed quickly`() {
        val s = ResponseSanitizer()
        val start = System.nanoTime()
        repeat(20_000) { s.clean("token ") }
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2_000)
    }

    @Test
    fun `each answer needs its own sanitizer so the capital applies again`() {
        assertEquals("Yes", ResponseSanitizer().clean("yes"))
        assertEquals("Yes", ResponseSanitizer().clean("yes"))
    }
}
