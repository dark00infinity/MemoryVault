package com.memoryvault.app.ml.facts

import com.memoryvault.app.ml.llm.OutputConstraint
import org.json.JSONObject

/** The document types and fact roles the model chooses from (task P11.2). Fixed lists, so the reply can be constrained to them. */
object FactVocabulary {
    val DOC_TYPES = listOf("bill", "receipt", "id_document", "ticket", "appointment", "policy", "warranty", "medical", "bank", "note", "other")
    val ROLES = listOf(
        "due_date", "amount_due", "amount_paid", "account_number", "policy_number", "expiry_date", "issue_date",
        "start_time", "end_time", "reference_number", "phone", "email", "other",
    )

    /** Largest number of facts asked for from one window of text. */
    const val MAX_FACTS = 24

    /**
     * The reply format as a pattern, for the library's constrained decoding:
     * {"doc_type":"bill","facts":[{"role":"due_date","value_id":3},{"role":"amount_due","value_id":5}]}
     * The model can only write one of the listed types and roles and a number; it cannot write a value.
     */
    val REPLY_PATTERN: String = run {
        val types = DOC_TYPES.joinToString("|")
        val roles = ROLES.joinToString("|")
        val fact = """\{"role":"($roles)","value_id":[0-9]{1,3}\}"""
        """\{"doc_type":"($types)","facts":\[($fact(,$fact){0,${MAX_FACTS - 1}})?\]\}"""
    }
}

/** What the model said about one window of an item's text. */
data class FactReply(val docType: String, val facts: List<Pair<String, Int>>)

/**
 * Roles by the model, values by code (task P11.2). For one item the model is shown its text and the numbered candidates
 * (see [CandidateExtractor]) and answers, under a fixed format, which document type it is and which candidate plays which
 * role. The value of each fact is then copied from the candidate's own span, so a wrong role is possible but a made-up
 * or misread value is not. A reply that is not in the format, or that names a candidate that does not exist, is dropped.
 *
 * [complete] runs one constrained, greedy completion (LlmService.complete) and returns null when no model is loaded.
 */
class FactExtractor(
    private val candidates: CandidateExtractor,
    private val complete: suspend (prompt: String, constraint: OutputConstraint) -> String?,
) {

    class Result(val docType: String, val facts: List<ExtractedFact>, val candidates: List<Candidate>)

    /**
     * The facts of an item's [text], read window by window (a long item does not fit one prompt). The document type is the
     * one most windows gave, ties going to the first window.
     */
    suspend fun extract(text: String, nowMillis: Long = System.currentTimeMillis()): Result? {
        val all = candidates.extract(text, nowMillis)
        if (all.isEmpty()) return Result("other", emptyList(), all)
        val types = ArrayList<String>()
        val facts = ArrayList<ExtractedFact>()
        for (window in windows(text, all)) {
            val reply = parse(complete(prompt(text, window), CONSTRAINT) ?: return null, window.map { it.id }.toSet()) ?: continue
            types.add(reply.docType)
            for ((role, id) in reply.facts) {
                if (role == "other") continue
                val candidate = window.first { it.id == id }
                if (facts.none { it.candidate.id == id && it.role == role }) facts.add(ExtractedFact(role, candidate))
            }
        }
        val docType = types.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { types.indexOf(it.key) }).firstOrNull()?.key ?: "other"
        return Result(docType, facts, all)
    }

    /** The candidates split into windows of at most [WINDOW_CHARS] characters of text (at least one candidate each). */
    internal fun windows(text: String, all: List<Candidate>): List<List<Candidate>> {
        val windows = ArrayList<List<Candidate>>()
        var current = ArrayList<Candidate>()
        var from = 0
        for (c in all) {
            if (current.isNotEmpty() && (c.end - from > WINDOW_CHARS || current.size >= MAX_CANDIDATES_PER_WINDOW)) {
                windows.add(current)
                current = ArrayList()
            }
            if (current.isEmpty()) from = c.start
            current.add(c)
        }
        if (current.isNotEmpty()) windows.add(current)
        return windows
    }

    internal fun prompt(text: String, window: List<Candidate>): String {
        val from = (window.first().start - CONTEXT_BEFORE).coerceAtLeast(0)
        val to = (window.last().end + CONTEXT_AFTER).coerceAtMost(text.length)
        return buildString {
            appendLine("You label the values found in a saved document. Read the text, then say what kind of document it is and which numbered value plays which role.")
            appendLine("Document types: ${FactVocabulary.DOC_TYPES.joinToString(", ")}.")
            appendLine("Roles: ${FactVocabulary.ROLES.joinToString(", ")}. Use only a role the text makes clear; leave a value out when unsure.")
            appendLine("Reply only with JSON: {\"doc_type\": <type>, \"facts\": [{\"role\": <role>, \"value_id\": <number>}]}")
            appendLine()
            appendLine("<text>")
            appendLine(text.substring(from, to))
            appendLine("</text>")
            appendLine()
            appendLine("Values:")
            append(candidates.render(window))
        }
    }

    companion object {
        val CONSTRAINT = OutputConstraint.Regex(FactVocabulary.REPLY_PATTERN)

        const val WINDOW_CHARS = 2500
        const val MAX_CANDIDATES_PER_WINDOW = 40
        const val CONTEXT_BEFORE = 200
        const val CONTEXT_AFTER = 200

        /** The reply as a [FactReply], or null when it is not in the format or names a value that is not in [validIds]. */
        fun parse(reply: String, validIds: Set<Int>): FactReply? {
            val json = try {
                JSONObject(reply.trim())
            } catch (e: Exception) {
                return null
            }
            val docType = json.optString("doc_type")
            if (docType !in FactVocabulary.DOC_TYPES) return null
            val array = json.optJSONArray("facts") ?: return null
            val facts = ArrayList<Pair<String, Int>>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: return null
                val role = item.optString("role")
                val id = item.optInt("value_id", -1)
                if (role !in FactVocabulary.ROLES || id !in validIds) return null
                facts.add(role to id)
            }
            return FactReply(docType, facts)
        }
    }
}
