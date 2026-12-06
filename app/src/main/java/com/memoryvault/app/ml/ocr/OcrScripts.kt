package com.memoryvault.app.ml.ocr

import android.icu.util.ULocale
import java.util.Locale

/** Which scripts the phone's owner is likely to have text in, worked out from their languages. */
object OcrScripts {

    /** The ISO 15924 code of Devanagari. */
    private const val DEVANAGARI = "Deva"

    /**
     * Whether any of [locales] is written in Devanagari (Hindi, Marathi, Nepali, Sanskrit and others). The script of a
     * language comes from ICU's data ("hi" is written in Devanagari, "hi-Latn" in Latin), not from a list kept here.
     */
    fun anyDevanagari(locales: List<Locale>): Boolean = locales.any { scriptOf(it) == DEVANAGARI }

    /** The four-letter script code ICU gives [locale], explicit in the tag ("hi-Latn") or the likely one for the language. */
    fun scriptOf(locale: Locale): String =
        ULocale.addLikelySubtags(ULocale.forLocale(locale)).script.orEmpty()
}
