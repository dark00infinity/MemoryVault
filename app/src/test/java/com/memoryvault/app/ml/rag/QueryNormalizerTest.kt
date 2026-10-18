package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Test

class QueryNormalizerTest {

    @Test
    fun `a question typed in capitals is lower cased`() {
        assertEquals("what is my passport number?", QueryNormalizer.normalize("WHAT IS MY PASSPORT NUMBER???"))
    }

    @Test
    fun `repeated punctuation and spaces are collapsed`() {
        assertEquals("what is my wifi password?", QueryNormalizer.normalize("   what   is my wifi password???   "))
        assertEquals("really? ok.", QueryNormalizer.normalize("really?? ok.."))
    }

    @Test
    fun `an ordinary question keeps its capitals`() {
        assertEquals("What is Aman's PNR?", QueryNormalizer.normalize("What is Aman's PNR?"))
        assertEquals("when does my UPI payment to Fresh Basket clear", QueryNormalizer.normalize("when does my UPI payment to Fresh Basket clear"))
    }

    @Test
    fun `very short capital words are left as typed`() {
        assertEquals("AI", QueryNormalizer.normalize("AI"))
        assertEquals("ID", QueryNormalizer.normalize("ID"))
    }

    @Test
    fun `scripts without letter case are untouched`() {
        val hindi = "मेरा पासपोर्ट नंबर क्या है"
        assertEquals(hindi, QueryNormalizer.normalize(hindi))
        assertEquals("बीमा पॉलिसी HDFC-7788", QueryNormalizer.normalize("बीमा  पॉलिसी  HDFC-7788"))
    }

    @Test
    fun `identifiers with digits in a shouted question are lower cased with the rest`() {
        assertEquals("what is XJ7K2P".lowercase(), QueryNormalizer.normalize("WHAT IS XJ7K2P"))
    }

    @Test
    fun `an empty question stays empty`() {
        assertEquals("", QueryNormalizer.normalize("   "))
    }
}
