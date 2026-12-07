package com.memoryvault.app.feature_home

import androidx.annotation.StringRes
import com.memoryvault.app.R
import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.data.room.FactEntity
import com.memoryvault.app.ml.facts.CandidateExtractor
import com.memoryvault.app.ml.facts.CandidateKind

/** One-tap native Android actions derived deterministically from an answer or saved item's facts. */
sealed interface AnswerAction {
    data class CopyCode(@StringRes val labelRes: Int, val value: String) : AnswerAction
    data class DialPhone(val phone: String) : AnswerAction
    data class AddCalendarEvent(
        val title: String,
        val dateMillis: Long,
        @StringRes val fallbackTitleRes: Int = R.string.action_default_reminder_title,
    ) : AnswerAction
}

object AnswerActions {

    fun fromAnswerAndFacts(
        answer: String,
        facts: List<FactEntity>,
        dateResolver: DateResolver?,
        eventTitleFallback: String,
    ): List<AnswerAction> {
        val out = ArrayList<AnswerAction>()
        val extractor = CandidateExtractor(dateResolver)
        val candidates = extractor.extract(answer)

        val nonPhoneFactValues = facts.asSequence()
            .filter { it.role != "phone" }
            .map { it.valueText.trim() }
            .toHashSet()
        val phone = candidates.firstOrNull { it.kind == CandidateKind.PHONE && it.text.trim() !in nonPhoneFactValues }?.text
            ?: facts.firstOrNull { it.role == "phone" && it.validTo == null }?.valueText
        if (!phone.isNullOrBlank()) {
            out.add(AnswerAction.DialPhone(phone.trim()))
        }

        val code = candidates.firstOrNull { it.kind == CandidateKind.IDENTIFIER }?.text
            ?: facts.firstOrNull {
                it.validTo == null && it.role in setOf("reference_number", "account_number", "policy_number")
            }?.valueText
        if (!code.isNullOrBlank()) {
            out.add(AnswerAction.CopyCode(labelRes = R.string.action_copy_id, value = code.trim()))
        }

        val dateMillis = candidates.firstOrNull { it.kind == CandidateKind.DATE && it.normalized != null }?.normalized
            ?: facts.firstOrNull {
                it.validTo == null && it.normalized != null && it.role in setOf("due_date", "expiry_date", "start_time")
            }?.normalized
        if (dateMillis != null) {
            val title = eventTitleFallback.trim().take(60)
            out.add(
                AnswerAction.AddCalendarEvent(
                    title = title,
                    dateMillis = dateMillis,
                    fallbackTitleRes = R.string.action_default_reminder_title,
                ),
            )
        }

        return out.take(3)
    }

    fun fromFactsOnly(facts: List<FactEntity>, itemTitle: String): List<AnswerAction> {
        val out = ArrayList<AnswerAction>()
        val active = facts.filter { it.validTo == null }
        active.firstOrNull { it.role == "phone" }?.let {
            out.add(AnswerAction.DialPhone(it.valueText))
        }
        active.firstOrNull { it.role in setOf("reference_number", "account_number", "policy_number") }?.let {
            val labelRes = when (it.role) {
                "policy_number" -> R.string.action_copy_policy
                "account_number" -> R.string.action_copy_account
                else -> R.string.action_copy_id
            }
            out.add(AnswerAction.CopyCode(labelRes = labelRes, value = it.valueText))
        }
        active.firstOrNull { it.normalized != null && it.role in setOf("due_date", "expiry_date", "start_time") }?.let {
            out.add(
                AnswerAction.AddCalendarEvent(
                    title = itemTitle.trim().take(60),
                    dateMillis = it.normalized!!,
                    fallbackTitleRes = R.string.action_saved_reminder_title,
                ),
            )
        }
        return out.take(3)
    }
}
