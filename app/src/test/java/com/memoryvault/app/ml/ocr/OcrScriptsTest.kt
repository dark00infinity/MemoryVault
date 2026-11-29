package com.memoryvault.app.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class OcrScriptsTest {

    @Test
    fun `languages written in Devanagari are recognised from ICU data`() {
        for (tag in listOf("hi", "hi-IN", "mr", "mr-IN", "ne", "sa", "kok", "en-IN-u-sd-x", "hi-Deva")) {
            val locale = Locale.forLanguageTag(tag)
            if (tag.startsWith("en")) continue // not a Devanagari language; covered below
            assertTrue("$tag", OcrScripts.anyDevanagari(listOf(locale)))
        }
    }

    @Test
    fun `other languages are not`() {
        for (tag in listOf("en", "en-IN", "fr", "ta", "te", "bn", "gu", "pa-IN", "ar", "ja", "hi-Latn")) {
            assertFalse("$tag is not written in Devanagari", OcrScripts.anyDevanagari(listOf(Locale.forLanguageTag(tag))))
        }
    }

    @Test
    fun `one Devanagari language among several is enough`() {
        assertTrue(OcrScripts.anyDevanagari(listOf(Locale.forLanguageTag("en-IN"), Locale.forLanguageTag("hi-IN"))))
        assertFalse(OcrScripts.anyDevanagari(emptyList()))
    }

    @Test
    fun `the script code is the four letter ISO one`() {
        assertEquals("Deva", OcrScripts.scriptOf(Locale.forLanguageTag("hi")))
        assertEquals("Latn", OcrScripts.scriptOf(Locale.forLanguageTag("en")))
        assertEquals("Taml", OcrScripts.scriptOf(Locale.forLanguageTag("ta")))
    }
}
