package com.memoryvault.app.ml.rag

import java.util.Locale

/**
 * Amounts without their grouping separators in the text the model reads, and with them again in the answer the person sees
 * (task R2.10, experiment 3). The 2B model garbles long digit strings when it copies them, most often around the commas
 * ("Rs 175,5000" for 17,500.00, "Rs 2,7,6,6.01" for 2,066.61, research/stage_report.py), so it is given "17500.00" to copy.
 * Only numbers written with grouping commas are touched; dates, references and the stored text are left as they are.
 */
object AmountGrouping {

    /** A number with grouping commas: "19,378.56", "1,00,000", "1,234,567"; not "1,2", "12:30" or a reference such as "HL-884210". */
    private val GROUPED = Regex("""(?<![\d.,])\d{1,3}(?:,\d{2,3})*,\d{3}(?:\.\d+)?(?![\d,])""")

    /** A number without grouping that may be one of the amounts written back: at least four digits before an optional fraction. */
    private val PLAIN = Regex("""(?<![\d.,\p{L}/-])\d{4,}(?:\.\d+)?(?![\d,\p{L}/-])""")

    /** [text] with every grouped number written without its commas. */
    fun ungroup(text: String): String = GROUPED.replace(text) { it.value.replace(",", "") }

    /** The grouped numbers of [text], keyed by their ungrouped form ("19378.56" to "19,378.56"). */
    fun groupedIn(text: String): Map<String, String> =
        GROUPED.findAll(text).associate { it.value.replace(",", "") to it.value }

    /**
     * [answer] with each number that was grouped in [evidence] (and only those, so a year or a count stays as it is) grouped
     * again in the way of [locale]: "17500.00" becomes "17,500.00" in English and "17.500,00" in German; for India, lakh
     * grouping, "1,00,000". The digits themselves are never changed.
     */
    fun regroup(answer: String, evidence: String, locale: Locale): String {
        val grouped = groupedIn(evidence)
        if (grouped.isEmpty()) return answer
        return PLAIN.replace(answer) { match -> if (match.value in grouped) format(match.value, locale) else match.value }
    }

    private fun format(plain: String, locale: Locale): String {
        val whole = plain.substringBefore('.')
        val fraction = plain.substringAfter('.', "")
        val format = android.icu.text.NumberFormat.getNumberInstance(locale).apply {
            isGroupingUsed = true
            minimumFractionDigits = fraction.length
            maximumFractionDigits = fraction.length
        }
        return format.format(java.math.BigDecimal(if (fraction.isEmpty()) whole else "$whole.$fraction"))
    }
}
