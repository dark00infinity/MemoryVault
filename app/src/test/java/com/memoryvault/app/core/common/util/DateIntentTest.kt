package com.memoryvault.app.core.common.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DateIntentTest {

    @Test
    fun `questions about when something was saved`() {
        for (q in listOf(
            "what did I upload yesterday", "summarise yesterday's uploaded bill", "anything saved on 12 oct",
            "documents I added last week", "what did I store today", "screenshots from today",
            "photos taken yesterday", "which files did I save 3 days ago", "Uploads from last friday",
        )) assertTrue(q, DateIntent.asksWhenSaved(q))
    }

    @Test
    fun `questions that only mention a date`() {
        for (q in listOf(
            "is my electricity bill due today", "when is my premium due 30 november", "what is due this week",
            "hotel check in 3 november", "who is Aman", "",
        )) assertFalse(q, DateIntent.asksWhenSaved(q))
    }

    @Test
    fun `words that merely contain a save word do not count`() {
        assertFalse(DateIntent.asksWhenSaved("the savers account"))
        assertFalse(DateIntent.asksWhenSaved("uploadable"))
        assertFalse(DateIntent.asksWhenSaved("restore"))
    }

    @Test
    fun `matching ignores case`() {
        assertTrue(DateIntent.asksWhenSaved("WHAT DID I UPLOAD TODAY"))
    }
}
