package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.domain.model.SavedListing
import com.memoryvault.app.core.domain.repository.ModelRepository
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

/** "What did I save on that day" is answered from the database, with no language model involved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ListingAnswerTest {

    private val models = mockk<ModelRepository>(relaxed = true)
    private val settings = mockk<SettingsDataStore>(relaxed = true)
    private val service = LlmService(RuntimeEnvironment.getApplication(), models, settings)

    private val day: LongRange = Calendar.getInstance().apply { clear(); set(2026, Calendar.OCTOBER, 11) }.let {
        it.timeInMillis until it.timeInMillis + 86_400_000L
    }

    private suspend fun answer(vararg names: String): String =
        service.generateStream(AnswerRequest("unused", "what did I save", listing = SavedListing(names.toList(), day)))
            .toList().joinToString("")

    @Test
    fun `one item is named with its day`() = runTest {
        val text = answer("water_bill.txt")
        assertTrue(text, text.contains("water_bill.txt"))
        assertTrue(text, text.contains("2026"))
    }

    @Test
    fun `several items are counted and all named`() = runTest {
        val text = answer("a.txt", "b.png", "c.pdf")
        assertTrue(text, text.contains("3"))
        for (name in listOf("a.txt", "b.png", "c.pdf")) assertTrue(text, text.contains(name))
    }

    private suspend fun unmatched(vararg names: String): String =
        service.generateStream(
            AnswerRequest("unused", "which movie did I watch", listing = SavedListing(names.toList(), day, contentNotFound = true)),
        ).toList().joinToString("")

    @Test
    fun `a list offered for a question that matched nothing says so and still names every item`() = runTest {
        val text = unmatched("a.txt", "b.png")
        assertTrue(text, text.contains("couldn't find"))
        assertTrue(text, text.contains("a.txt") && text.contains("b.png") && text.contains("2"))
    }

    @Test
    fun `a single item is named in the same way`() = runTest {
        val text = unmatched("only.txt")
        assertTrue(text, text.contains("couldn't find") && text.contains("only.txt"))
    }

    @Test
    fun `the model is never loaded for a listing`() = runTest {
        answer("a.txt")
        verify(exactly = 0) { models.getAvailableModels() }
    }

    @Test
    fun `the text has no asterisks or em dashes and starts with a capital`() = runTest {
        val text = answer("a.txt", "b.txt")
        assertFalse(text.contains('*') || text.contains('—'))
        assertTrue(text.first().isUpperCase())
    }

    @Test
    fun `a period is written as a range`() = runTest {
        val week = day.first until day.first + 7 * 86_400_000L
        val text = service.generateStream(AnswerRequest("", listing = SavedListing(listOf("a.txt"), week))).toList().joinToString("")
        assertTrue(text, text.contains("11") && text.contains("17"))
    }

    @Test
    fun `an answer streams in several pieces`() = runTest {
        val pieces = service.generateStream(AnswerRequest("", listing = SavedListing(listOf("a.txt", "b.txt"), day))).toList()
        assertTrue(pieces.size > 3)
        assertEquals(pieces.joinToString(""), pieces.joinToString(""))
    }
}
