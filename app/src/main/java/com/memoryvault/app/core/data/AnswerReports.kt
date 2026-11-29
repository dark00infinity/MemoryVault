package com.memoryvault.app.core.data

import com.memoryvault.app.BuildConfig
import com.memoryvault.app.core.data.room.AnswerReportDao
import com.memoryvault.app.core.data.room.AnswerReportEntity
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Why a person reports an answer. */
enum class ReportReason { WRONG, MISSING, HARMFUL, OTHER }

/**
 * "Report this answer": Google Play requires that people can report AI-generated content without leaving the app. A report
 * is saved in the encrypted database on the phone (the question, the answer, which items were shown, the reason and an
 * optional note). Nothing is sent anywhere by the app: from Settings the person can open a draft e-mail that holds the
 * reports as plain text, read it, and send it or not. Reports are also the best source of real near-miss questions.
 */
@Singleton
class AnswerReports @Inject constructor(private val dao: AnswerReportDao) {

    val count: Flow<Int> = dao.count()

    suspend fun save(question: String, answer: String, sourceIds: List<String>, reason: ReportReason, note: String) {
        dao.insert(
            AnswerReportEntity(
                id = UUID.randomUUID().toString(),
                question = question.trim(),
                answer = answer.trim(),
                sourceIds = sourceIds.joinToString(","),
                reason = reason.name,
                note = note.trim(),
                createdAt = System.currentTimeMillis(),
                appVersion = BuildConfig.VERSION_NAME,
            ),
        )
    }

    suspend fun clear() = dao.clear()

    /** All reports as text for a person to read before sending; null when there are none. */
    suspend fun summary(): String? = summaryOf(dao.all())

    companion object {
        /** The text of [reports], newest first. File names are not included, only how many items were shown. */
        fun summaryOf(reports: List<AnswerReportEntity>): String? {
            if (reports.isEmpty()) return null
            val format = SimpleDateFormat("d MMM yyyy HH:mm", Locale.ENGLISH)
            return buildString {
                append("MemoryVault answer reports (app version ${reports.first().appVersion}, ${reports.size} reports)\n")
                append("Nothing here was sent by the app: you are reading a draft.\n")
                reports.forEachIndexed { index, r ->
                    append("\n#${index + 1}  ${format.format(Date(r.createdAt))}  reason: ${r.reason}\n")
                    append("Question: ${r.question}\n")
                    append("Answer: ${r.answer}\n")
                    append("Items shown: ${if (r.sourceIds.isBlank()) 0 else r.sourceIds.split(",").size}\n")
                    if (r.note.isNotBlank()) append("Note: ${r.note}\n")
                }
            }
        }
    }
}
