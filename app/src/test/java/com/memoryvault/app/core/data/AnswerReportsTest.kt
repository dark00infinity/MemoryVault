package com.memoryvault.app.core.data

import androidx.room.Room
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AnswerReportsTest {

    private lateinit var db: MemoryVaultDatabase
    private lateinit var reports: AnswerReports

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MemoryVaultDatabase::class.java).allowMainThreadQueries().build()
        reports = AnswerReports(db.answerReportDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `no reports gives no summary and a count of zero`() = runTest {
        assertNull(reports.summary())
        assertEquals(0, reports.count.first())
    }

    @Test
    fun `a saved report is counted and written into the summary`() = runTest {
        reports.save("how much is the rent", "Your rent is Rs 20,000.", listOf("f1", "f2"), ReportReason.WRONG, "it is 18,500")
        assertEquals(1, reports.count.first())
        val text = reports.summary()!!
        assertTrue(text.contains("reason: WRONG"))
        assertTrue(text.contains("Question: how much is the rent"))
        assertTrue(text.contains("Answer: Your rent is Rs 20,000."))
        assertTrue(text.contains("Items shown: 2"))
        assertTrue(text.contains("Note: it is 18,500"))
    }

    @Test
    fun `file names and ids of the items are not in the text that is sent`() = runTest {
        reports.save("q", "a", listOf("secret-file-id-123"), ReportReason.MISSING, "")
        assertFalse(reports.summary()!!.contains("secret-file-id-123"))
    }

    @Test
    fun `reports are listed newest first and an empty note is left out`() = runTest {
        reports.save("first question", "a1", emptyList(), ReportReason.OTHER, "")
        Thread.sleep(5)
        reports.save("second question", "a2", emptyList(), ReportReason.HARMFUL, "")
        val text = reports.summary()!!
        assertTrue(text.indexOf("second question") < text.indexOf("first question"))
        assertFalse(text.contains("Note:"))
        assertTrue(text.contains("Items shown: 0"))
    }

    @Test
    fun `reports can be cleared once they are sent`() = runTest {
        reports.save("q", "a", emptyList(), ReportReason.WRONG, "")
        reports.clear()
        assertEquals(0, reports.count.first())
        assertNull(reports.summary())
    }

    @Test
    fun `the summary says that nothing was sent by the app`() = runTest {
        reports.save("q", "a", emptyList(), ReportReason.WRONG, "")
        assertTrue(reports.summary()!!.contains("Nothing here was sent by the app"))
    }
}
