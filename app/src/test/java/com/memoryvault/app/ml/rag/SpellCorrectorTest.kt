package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpellCorrectorTest {

    private val corrector = SpellCorrector(
        mapOf(
            "passport" to 3, "appointment" to 8, "happen" to 2, "insurance" to 5, "renews" to 4, "renewal" to 1,
            "electricity" to 6, "bill" to 9, "when" to 20, "plumber" to 1, "plumber's" to 1, "5521" to 2,
            "alice" to 2, "aman" to 3, "amar" to 1,
        ),
    )

    @Test
    fun `a missing letter is put back`() {
        assertEquals("passport", corrector.correction("passprt"))
        assertEquals("appointment", corrector.correction("apointment"))
    }

    @Test
    fun `an extra letter is removed`() {
        assertEquals("insurance", corrector.correction("insuurance"))
    }

    @Test
    fun `a changed letter is fixed`() {
        assertEquals("electricity", corrector.correction("electricitu"))
    }

    @Test
    fun `swapped neighbours are fixed`() {
        assertEquals("appointment", corrector.correction("appointmnet"))
        assertEquals("insurance", corrector.correction("insuarnce"))
    }

    @Test
    fun `swapped neighbours are fixed from five letters`() {
        val vocab = SpellCorrector(mapOf("hotel" to 4, "phone" to 3, "flight" to 5, "bills" to 2))
        assertEquals("hotel", vocab.correction("htoel"))
        assertEquals("phone", vocab.correction("phoen"))
        assertEquals("flight", vocab.correction("fligth"))
        assertEquals("bills", vocab.correction("blils"))
    }

    @Test
    fun `a five letter word that is one deletion away but not a swap is left alone`() {
        val vocab = SpellCorrector(mapOf("hotel" to 4, "happen" to 2))
        assertNull(vocab.correction("hotl"))
        assertNull(vocab.correction("hapen"))
    }

    @Test
    fun `a swapped word is not changed when the swap is not a saved word`() {
        val vocab = SpellCorrector(mapOf("hotel" to 4))
        assertNull(vocab.correction("hlote"))
        assertNull(vocab.correction("htoes"))
    }

    @Test
    fun `a word that is saved is never changed`() {
        assertNull(corrector.correction("passport"))
        assertNull(corrector.correction("renewal"))
    }

    @Test
    fun `two typos are not corrected`() {
        assertNull(corrector.correction("pasprt"))
    }

    @Test
    fun `the first letter must match`() {
        assertNull(corrector.correction("zassport"))
    }

    @Test
    fun `short words and numbers are left alone`() {
        assertNull(corrector.correction("bil"))
        assertNull(corrector.correction("wehn")) // one swap from "when", but short words are never changed
        assertNull(corrector.correction("hapen"))
        assertNull(corrector.correction("5522"))
        assertNull(corrector.correction("a1b2c3"))
    }

    @Test
    fun `a name one letter from two saved names takes the more frequent`() {
        val names = SpellCorrector(mapOf("kapoor" to 3, "kapoon" to 1))
        assertEquals("kapoor", names.correction("kapoom"))
    }

    @Test
    fun `an unknown word with no neighbour stays as typed`() {
        assertNull(corrector.correction("xylophone"))
    }

    @Test
    fun `empty vocabulary corrects nothing`() {
        assertNull(SpellCorrector(emptyMap()).correction("passprt"))
    }

    @Test
    fun `works for other scripts`() {
        val hindi = SpellCorrector(mapOf("बिजलीविभाग" to 3, "बिल" to 5))
        assertEquals("बिजलीविभाग", hindi.correction("बिजलीविभग"))
    }

    @Test
    fun `edit check covers insert delete substitute and swap`() {
        assertTrue(SpellCorrector.withinOneEdit("cat", "cart"))
        assertTrue(SpellCorrector.withinOneEdit("cart", "cat"))
        assertTrue(SpellCorrector.withinOneEdit("cat", "cut"))
        assertTrue(SpellCorrector.withinOneEdit("form", "from"))
        assertFalse(SpellCorrector.withinOneEdit("cat", "cat"))
        assertFalse(SpellCorrector.withinOneEdit("cat", "dog"))
        assertFalse(SpellCorrector.withinOneEdit("abcd", "acbd".replace('b', 'x')))
        assertFalse(SpellCorrector.withinOneEdit("ab", "abcd"))
    }
}
