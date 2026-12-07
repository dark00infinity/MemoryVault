package com.memoryvault.app.ml.facts

import com.memoryvault.app.core.common.date.DateResolver
import java.util.Currency

enum class CandidateKind { AMOUNT, DATE, IDENTIFIER, PHONE, EMAIL, QUANTITY }

/**
 * A value found in an item's text by code, with where it is. [normalized] is the date's local midnight in milliseconds
 * or the amount in minor units (paise or cents); null for the other kinds. The model later says what role each candidate
 * plays, by its [id], and never writes a value itself.
 */
data class Candidate(
    val id: Int,
    val kind: CandidateKind,
    val text: String,
    val start: Int,
    val end: Int,
    val normalized: Long? = null,
)

/**
 * Finds the values in a text that could be facts (task P11.1): amounts with a currency sign or code, dates, e-mail
 * addresses, phone numbers, quantities (a number with a unit: "38.90 GB", "412 kWh", "30 days") and identifiers (a word that
 * contains digits, such as "HL-884210"). Every candidate is a
 * stretch of the original text, so a value shown later is always copied from the text. Where two kinds overlap, the first of
 * e-mail, date, amount, phone, identifier wins. Candidates are numbered from 1 in the order they appear.
 */
class CandidateExtractor(private val dates: DateResolver?) {

    fun extract(text: String, nowMillis: Long = System.currentTimeMillis()): List<Candidate> {
        val taken = ArrayList<IntRange>()
        val found = ArrayList<Triple<CandidateKind, IntRange, Long?>>()

        fun add(kind: CandidateKind, range: IntRange, normalized: Long? = null) {
            if (taken.any { it.first <= range.last && range.first <= it.last }) return
            taken.add(range)
            found.add(Triple(kind, range, normalized))
        }

        for (m in EMAIL.findAll(text)) add(CandidateKind.EMAIL, m.range)
        dates?.findExplicitDates(text, nowMillis, DateResolver.YearRule.NEAREST)?.forEach { d ->
            if (d.end > d.start) add(CandidateKind.DATE, d.start until d.end, d.dayStartMillis)
        }
        for (m in AMOUNT.findAll(text)) add(CandidateKind.AMOUNT, m.range, minorUnits(m.groupValues[1]))
        for (m in QUANTITY.findAll(text)) add(CandidateKind.QUANTITY, m.range)
        for (m in PHONE.findAll(text)) if (isPlausiblePhone(m.value)) add(CandidateKind.PHONE, m.range)
        for (m in WORD.findAll(text)) {
            val word = m.value.trim { !it.isLetterOrDigit() }
            if (isIdentifier(word)) {
                val start = m.range.first + m.value.indexOf(word)
                add(CandidateKind.IDENTIFIER, start until start + word.length)
            }
        }
        return found.sortedBy { it.second.first }.mapIndexed { index, (kind, range, normalized) ->
            Candidate(index + 1, kind, text.substring(range.first, range.last + 1), range.first, range.last + 1, normalized)
        }
    }

    private fun isIdentifier(word: String): Boolean {
        val digits = word.count { it.isDigit() }
        if (digits == 0) return false
        // "HL-884210", "6E-2194", "K9L2PQ" or a long number; not "2", "10th" or "12:30".
        return digits >= 4 || (digits >= 2 && word.any { it.isLetter() } && word.length >= 5)
    }

    companion object {
        /** The amount in minor units: "1,284.50" is 128450, "45,000" is 4500000. */
        fun minorUnits(number: String): Long? {
            val plain = number.replace(",", "")
            val whole = plain.substringBefore('.').toLongOrNull() ?: return null
            val fraction = plain.substringAfter('.', "").take(2).padEnd(2, '0').toLongOrNull() ?: 0L
            return whole * 100 + fraction
        }

        private fun isPlausiblePhone(raw: String): Boolean {
            val digits = raw.filter { it.isDigit() }
            if (digits.length !in 10..13) return false
            val formatted = raw.startsWith("+") || raw.any { it == ' ' || it == '-' }
            if (formatted) return true
            return digits.length == 10 || digits.startsWith("1800") || digits.startsWith("1860")
        }

        private val EMAIL = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")

        // A currency sign or one of the world's currency codes (from the platform) in front of the number.
        private val CURRENCY_CODES: String = Currency.getAvailableCurrencies().map { it.currencyCode }.sorted().joinToString("|")
        private val AMOUNT = Regex("""(?:Rs\.?|₹|₨|[$€£¥]|\b(?:$CURRENCY_CODES)\b)\s?(\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?|\d+(?:\.\d{1,2})?)""")

        // A number with a unit after it. Percentages, data, energy, distance, weight, time and counts the bills of a phone or a power company use.
        private val QUANTITY = Regex("""(?<![\p{L}\p{N}])\d{1,3}(?:,\d{2,3})*(?:\.\d+)?\s?(?:%|(?:GB|MB|KB|TB|kWh|kW|KVA|kVA|units?|km|kg|mg|ml|min(?:ute)?s?|hours?|hrs?|days?|months?|years?|calls?|SMS|messages?|items?|pcs)(?![\p{L}\p{N}]))""", RegexOption.IGNORE_CASE)

        private val PHONE = Regex("""(?<![\d,.])\+?\d[\d\s\-]{8,16}\d(?![\d,])""")
        private val WORD = Regex("""[\p{L}\p{N}][\p{L}\p{N}\-_/]*[\p{L}\p{N}]|[\p{N}]""")
    }

    /** The candidates as numbered lines for a prompt: "[3] amount: Rs 1,284.50". */
    fun render(candidates: List<Candidate>): String =
        candidates.joinToString("\n") { "[${it.id}] ${it.kind.name.lowercase()}: ${it.text}" }
}
