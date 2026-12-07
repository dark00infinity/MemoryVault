package com.memoryvault.app.ml.facts

import android.content.Context
import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.data.room.FactDao
import com.memoryvault.app.core.data.room.FactEntity
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.ml.rag.LlmService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates pointer-constrained structured extraction ([FactExtractor] when the 2B model is
 * loaded, paired with deterministic label classification for fast background ingest) and writes
 * versioned facts into the bitemporal [FactStore].
 */
@Singleton
class FactLedgerService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dateResolver: DateResolver,
    private val factStore: FactStore,
    private val factDao: FactDao,
    private val llmService: LlmService,
) {
    private val candidateExtractor = CandidateExtractor(dateResolver)
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    suspend fun indexMemory(
        memoryId: String,
        text: String,
        capturedMillis: Long,
        useLlm: Boolean = false,
    ): List<FactEntity> = withContext(Dispatchers.IO) {
        if (text.isBlank()) {
            factDao.deleteForMemory(memoryId)
            return@withContext emptyList()
        }
        val candidates = candidateExtractor.extract(text, capturedMillis)
        val llmResult = if (useLlm && llmService.isModelLoaded() && candidates.isNotEmpty()) {
            val extractor = FactExtractor(candidateExtractor) { prompt, constraint ->
                llmService.complete(prompt, maxTokens = 256, greedy = true, constraint = constraint)
            }
            runCatching { extractor.extract(text, capturedMillis) }.getOrNull()
        } else {
            null
        }

        val deterministic = classifyByContext(text, candidates)
        val docType = llmResult?.docType?.takeIf { it != "other" } ?: deterministic.docType
        val mergedFacts = if (llmResult != null && llmResult.facts.isNotEmpty()) {
            val existingIds = llmResult.facts.map { it.candidate.id }.toHashSet()
            llmResult.facts + deterministic.facts.filter { it.candidate.id !in existingIds }
        } else {
            deterministic.facts
        }
        if (mergedFacts.isEmpty()) {
            factDao.deleteForMemory(memoryId)
            return@withContext emptyList()
        }

        val docMillis = resolvedDocumentMillis(mergedFacts, capturedMillis)
        val stored = factStore.replace(memoryId, docType, docMillis, mergedFacts, System.currentTimeMillis())
        prefs.edit().putBoolean(attemptKey(memoryId, text.length), true).apply()
        stored
    }

    /** Backfills facts for existing READY memories that do not yet have any row in `facts`. */
    suspend fun backfillMissingFacts(memories: List<MemoryItem>, maxPerRun: Int = MAX_BACKFILL_PER_RUN) =
        withContext(Dispatchers.IO) {
            val indexed = factDao.indexedMemoryIds().toHashSet()
            val pending = memories.asSequence()
                .filter { it.status == MemoryStatus.READY && it.id !in indexed }
                .map { mem ->
                    val text = listOf(mem.ocrText, mem.extractedText, mem.userNote)
                        .filter { it.isNotBlank() }
                        .joinToString("\n\n")
                    mem to text
                }
                .filter { (mem, text) ->
                    text.isNotBlank() && !prefs.getBoolean(attemptKey(mem.id, text.length), false)
                }
                .take(maxPerRun)
                .toList()
            for ((mem, text) in pending) {
                val docMillis = mem.capturedDate.takeIf { it > 0L } ?: mem.uploadDate
                indexMemory(mem.id, text, docMillis, useLlm = false)
                prefs.edit().putBoolean(attemptKey(mem.id, text.length), true).apply()
            }
        }

    internal fun classifyByContext(text: String, candidates: List<Candidate>): Classification {
        val docType = detectDocType(text)
        val facts = ArrayList<ExtractedFact>()
        for (c in candidates) {
            val role = roleFor(text, c, docType)
            if (role != null) {
                facts.add(ExtractedFact(role, c))
            }
        }
        if (facts.none { it.role == "amount_paid" || it.role == "amount_due" } &&
            (docType == "bill" || docType == "receipt")
        ) {
            extractFallbackPaymentAmount(text, candidates)?.let { facts.add(it) }
        }
        return Classification(docType, facts)
    }

    /**
     * Recovers payment amounts from UPI / GPay screenshots where ML Kit drops the hero currency glyph
     * (e.g. `842.15\nCompleted` or `78,250\nPaid`), strictly when accompanied by completed/paid markers.
     */
    private fun extractFallbackPaymentAmount(
        text: String,
        existingCandidates: List<Candidate>,
    ): ExtractedFact? {
        val paymentContext = Regex("""(?<![A-Za-z0-9])(?:completed|paid|payment\s+to)(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
        if (!paymentContext.containsMatchIn(text)) return null
        val occupied = existingCandidates.map { it.start until it.end }
        val nextId = (existingCandidates.maxOfOrNull { it.id } ?: 0) + 1
        for (m in UNPREFIXED_AMOUNT_REGEX.findAll(text)) {
            val r = m.range
            if (occupied.any { it.first <= r.last && r.first <= it.last }) continue
            val ctxStart = maxOf(0, r.first - 48)
            val ctxEnd = minOf(text.length, r.last + 48)
            val window = text.substring(ctxStart, ctxEnd)
            if (!paymentContext.containsMatchIn(window)) continue
            val minor = CandidateExtractor.minorUnits(m.value) ?: continue
            if (minor <= 0L) continue
            return ExtractedFact(
                role = "amount_paid",
                candidate = Candidate(nextId, CandidateKind.AMOUNT, m.value, r.first, r.last + 1, minor),
            )
        }
        return null
    }

    internal data class Classification(val docType: String, val facts: List<ExtractedFact>)

    private fun resolvedDocumentMillis(facts: List<ExtractedFact>, fallbackMillis: Long): Long {
        val preferred = facts.firstOrNull { it.role == "issue_date" }?.candidate?.normalized
            ?: facts.firstOrNull { it.role == "start_time" }?.candidate?.normalized
            ?: facts.firstOrNull { it.role == "due_date" }?.candidate?.normalized
        return preferred ?: fallbackMillis
    }

    private fun detectDocType(text: String): String = when {
        MEDICAL_REGEX.containsMatchIn(text) -> "medical"
        TICKET_REGEX.containsMatchIn(text) -> "ticket"
        POLICY_REGEX.containsMatchIn(text) -> "policy"
        WARRANTY_REGEX.containsMatchIn(text) -> "warranty"
        BILL_REGEX.containsMatchIn(text) -> "bill"
        RECEIPT_REGEX.containsMatchIn(text) -> "receipt"
        APPOINTMENT_REGEX.containsMatchIn(text) -> "appointment"
        BANK_REGEX.containsMatchIn(text) -> "bank"
        ID_REGEX.containsMatchIn(text) -> "id_document"
        else -> "note"
    }

    private fun roleFor(text: String, c: Candidate, docType: String): String? {
        val lineStart = text.lastIndexOf('\n', (c.start - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val prevLineStart = if (lineStart > 1) {
            text.lastIndexOf('\n', (lineStart - 2).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        } else {
            lineStart
        }
        val windowStart = maxOf(prevLineStart, c.start - 56)
        val windowEnd = minOf(text.length, c.end + 28)
        val ctx = text.substring(windowStart, windowEnd)
        val before = text.substring(windowStart, c.start)

        return when (c.kind) {
            CandidateKind.EMAIL -> "email"
            CandidateKind.PHONE -> identifierRoleFromLabel(before) ?: "phone"
            CandidateKind.DATE -> when {
                DUE_DATE_REGEX.containsMatchIn(before) -> "due_date"
                EXPIRY_DATE_REGEX.containsMatchIn(before) -> "expiry_date"
                docType == "ticket" || START_TICKET_REGEX.containsMatchIn(before) -> "start_time"
                docType == "appointment" || START_APPT_REGEX.containsMatchIn(before) -> "start_time"
                ISSUE_DATE_BEFORE_REGEX.containsMatchIn(before) || ISSUE_DATE_CTX_REGEX.containsMatchIn(ctx) -> "issue_date"
                else -> null
            }
            CandidateKind.AMOUNT -> when {
                AMOUNT_DUE_CTX_REGEX.containsMatchIn(ctx) || AMOUNT_DUE_BEFORE_REGEX.containsMatchIn(before) -> "amount_due"
                AMOUNT_PAID_CTX_REGEX.containsMatchIn(ctx) -> "amount_paid"
                AMOUNT_TOTAL_BEFORE_REGEX.containsMatchIn(before) -> if (docType == "receipt") "amount_paid" else "amount_due"
                else -> null
            }
            CandidateKind.IDENTIFIER -> identifierRoleFromLabel(before)
            CandidateKind.QUANTITY -> null
        }
    }

    private fun identifierRoleFromLabel(before: String): String? = when {
        POLICY_ROLE_REGEX.containsMatchIn(before) -> "policy_number"
        ACCOUNT_ROLE_REGEX.containsMatchIn(before) -> "account_number"
        REF_ROLE_REGEX.containsMatchIn(before) -> "reference_number"
        else -> null
    }

    private fun attemptKey(memoryId: String, length: Int): String = "$memoryId:$length"

    private companion object {
        const val PREFS_NAME = "fact_ledger_backfill"
        const val MAX_BACKFILL_PER_RUN = 20

        private fun termsRegex(vararg terms: String): Regex {
            val pattern = terms
                .sortedByDescending { it.length }
                .joinToString("|") { Regex.escape(it) }
            return Regex("(?<![A-Za-z0-9])(?:$pattern)(?![A-Za-z0-9])", RegexOption.IGNORE_CASE)
        }

        val MEDICAL_REGEX = termsRegex("prescription", "uhid", "doctor", "dr.", "clinic", "hospital", "tablet", "medical centre")
        val TICKET_REGEX = termsRegex("pnr", "irctc", "boarding", "flight", "shatabdi", "vandebharat", "indigo", "train", "bus", "ticket details")
        val POLICY_REGEX = termsRegex("policy no", "policy number", "insurance", "sum insured", "insurer")
        val WARRANTY_REGEX = termsRegex("warranty", "serial no", "guarantee")
        val BILL_REGEX = termsRegex("bill number", "bill date", "due date", "electricity", "indraprastha gas", "igl", "water bill", "invoice")
        val RECEIPT_REGEX = termsRegex("subtotal", "grand total", "order summary", "receipt", "uber", "promotion applied")
        val APPOINTMENT_REGEX = termsRegex("appointment", "scheduled for", "visit on")
        val BANK_REGEX = termsRegex("ifsc", "bank statement", "account balance", "upi ref")
        val ID_REGEX = termsRegex("passport", "driving licence", "driver license", "aadhaar", "pan card")

        val DUE_DATE_REGEX = termsRegex("due", "pay by", "last date")
        val EXPIRY_DATE_REGEX = termsRegex("expiry", "expires", "expired", "expiration", "valid till", "valid until", "valid thru")
        val START_TICKET_REGEX = termsRegex("departure", "boarding", "pickup")
        val START_APPT_REGEX = termsRegex("visit on", "appointment")
        val ISSUE_DATE_BEFORE_REGEX = termsRegex("bill date", "issued")
        val ISSUE_DATE_CTX_REGEX = termsRegex("paid")
        val AMOUNT_DUE_CTX_REGEX = termsRegex("due", "payable")
        val AMOUNT_DUE_BEFORE_REGEX = termsRegex("bill")
        val AMOUNT_PAID_CTX_REGEX = termsRegex("paid", "completed")
        val AMOUNT_TOTAL_BEFORE_REGEX = termsRegex("total", "price", "fare")
        val POLICY_ROLE_REGEX = termsRegex("policy", "policy no", "policy number")
        val ACCOUNT_ROLE_REGEX = termsRegex("account", "bp no", "bp number", "consumer")
        val REF_ROLE_REGEX = termsRegex("pnr", "uhid", "bill no", "bill number", "booking", "transaction", "order", "invoice", "ref", "reference", "reference no", "reference number", "hip id")
        val UNPREFIXED_AMOUNT_REGEX = Regex("""(?<![\d.])(?:\d{1,3}(?:,\d{2,3})+(?:\.\d{1,2})?|\d{1,7}\.\d{2})(?![\d.])""")
    }
}
