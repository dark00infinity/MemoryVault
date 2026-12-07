package com.memoryvault.app.feature_home

import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.date.IcuRelativeDates
import com.memoryvault.app.core.data.room.FactEntity
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class AnswerActionsTest {

    @Test
    fun `extracts dial copy and calendar actions from answer and active facts`() {
        val resolver = DateResolver(IcuRelativeDates(listOf(Locale.ENGLISH)), listOf(Locale.ENGLISH))
        val dueMillis = 1779235200000L
        val facts = listOf(
            FactEntity(
                id = "f1",
                memoryId = "m1",
                chunkId = "",
                role = "phone",
                docType = "medical",
                valueText = "9560647599",
                start = 0,
                end = 10,
                normalized = null,
                validFrom = 1L,
                validTo = null,
                supersededBy = null,
                createdAt = 1L,
            ),
            FactEntity(
                id = "f2",
                memoryId = "m1",
                chunkId = "",
                role = "due_date",
                docType = "bill",
                valueText = "May 20, 2026",
                start = 11,
                end = 23,
                normalized = dueMillis,
                validFrom = 1L,
                validTo = null,
                supersededBy = null,
                createdAt = 1L,
            ),
        )
        val actions = AnswerActions.fromAnswerAndFacts(
            answer = "Your bill number is 190003090768.",
            facts = facts,
            dateResolver = resolver,
            eventTitleFallback = "IGL Gas Bill",
        )
        assertTrue(actions.any { it is AnswerAction.DialPhone && it.phone == "9560647599" })
        assertTrue(actions.any { it is AnswerAction.CopyCode && it.value == "190003090768" })
        assertTrue(actions.any { it is AnswerAction.AddCalendarEvent && it.dateMillis == dueMillis })
    }
}
