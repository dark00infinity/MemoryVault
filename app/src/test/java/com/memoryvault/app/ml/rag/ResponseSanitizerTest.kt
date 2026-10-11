package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Test

class ResponseSanitizerTest {

    private fun run(vararg tokens: String): String {
        val s = ResponseSanitizer()
        return tokens.joinToString("") { s.clean(it) }
    }

    @Test
    fun `bold markers are removed`() {
        assertEquals("Amount due: Rs 1,284.50", run("**Amount due:**", " Rs 1,284.50"))
    }

    @Test
    fun `split bold markers are removed`() {
        assertEquals("Due date", run("*", "*", "Due date", "*", "*"))
    }

    @Test
    fun `line start bullet becomes a dash`() {
        assertEquals("- One\n- two", run("* one\n", "* two"))
    }

    @Test
    fun `em dash is replaced`() {
        assertEquals("Pune - a bakery", run("Pune ", "\u2014", " a bakery"))
    }

    @Test
    fun `no asterisk or em dash survives`() {
        val out = run("*a* \u2014 **b**\n* c")
        assertEquals(false, out.contains('*') || out.contains('\u2014'))
    }

    @Test
    fun `first letter is capitalized once`() {
        assertEquals("You saved a note, and more", run("you ", "saved a note, ", "and more"))
    }

    @Test
    fun `later lowercase sentences are left alone`() {
        assertEquals("Done. then", run("done", ". then"))
    }
}
