package com.memoryvault.app.ml.ocr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPageTextTest {

    @Test
    fun `a page with real text is read from its text layer`() {
        assertTrue(PdfPageText.usable("Electricity bill. Consumer number 1100234. Amount due Rs 1,284.50 on 5 December 2026."))
    }

    @Test
    fun `a scan has no text layer and is read as a picture`() {
        assertFalse(PdfPageText.usable(null))
        assertFalse(PdfPageText.usable(""))
        assertFalse(PdfPageText.usable("   \n \n"))
    }

    @Test
    fun `a page that is a picture with a short caption is read as a picture`() {
        // Under 50 letters and digits: the caption would hide the real content of the page.
        assertFalse(PdfPageText.usable("Scanned by CamScanner"))
        assertFalse(PdfPageText.usable("Page 3 of 12 --------- 2026-11-03"))
    }

    @Test
    fun `punctuation and spaces do not count as text`() {
        assertFalse(PdfPageText.usable("........ ,,,,,,,, -------- ******** ~~~~~~~~ ======== ++++++++ ########"))
    }

    @Test
    fun `other scripts count`() {
        assertTrue(PdfPageText.usable("बिजली का बिल। उपभोक्ता संख्या ११००२३४। देय राशि १२८४ रुपये। अंतिम तिथि पाँच दिसंबर दो हज़ार छब्बीस।"))
    }

    @Test
    fun `exactly the minimum is enough`() {
        assertTrue(PdfPageText.usable("a".repeat(PdfPageText.MIN_READABLE_CHARACTERS)))
        assertFalse(PdfPageText.usable("a".repeat(PdfPageText.MIN_READABLE_CHARACTERS - 1)))
    }
}
