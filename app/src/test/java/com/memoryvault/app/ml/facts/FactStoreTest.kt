package com.memoryvault.app.ml.facts

import androidx.room.Room
import com.memoryvault.app.core.data.room.MemoryEntity
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class FactStoreTest {

    private lateinit var db: MemoryVaultDatabase
    private lateinit var store: FactStore

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MemoryVaultDatabase::class.java).allowMainThreadQueries().build()
        store = FactStore(db.factDao())
    }

    @After
    fun tearDown() = db.close()

    private fun memory(id: String) = MemoryEntity(
        id = id, filename = "$id.pdf", title = id, uploadDate = 0, modifiedDate = 0, mimeType = "application/pdf", size = 1, tags = "", userNote = "",
        ocrText = "", extractedText = "", chunkIds = "", localPath = "", status = "READY", type = "PDF", errorMessage = "",
    )

    private fun fact(role: String, text: String, start: Int = 0, normalized: Long? = null) =
        ExtractedFact(role, Candidate(1, CandidateKind.IDENTIFIER, text, start, start + text.length, normalized))

    private fun billFacts(account: String, due: String, amount: String) =
        listOf(fact("account_number", account, 0), fact("due_date", due, 20), fact("amount_due", amount, 40, 128450))

    @Test
    fun `facts are stored with their text, place and role`() = runBlocking {
        db.memoryDao().insertMemory(memory("bill_sep"))
        val stored = store.replace("bill_sep", "bill", 1000, billFacts("4821 7733 09", "20 Sep 2026", "Rs 3,418.50"))
        assertEquals(3, stored.size)
        val back = db.factDao().forMemory("bill_sep")
        assertEquals(listOf("account_number", "due_date", "amount_due"), back.map { it.role })
        assertEquals("Rs 3,418.50", back.single { it.role == "amount_due" }.valueText)
        assertEquals(128450L, back.single { it.role == "amount_due" }.normalized)
        assertTrue(back.all { it.validTo == null && it.supersededBy == null })
    }

    @Test
    fun `reading an item again replaces its own facts`() = runBlocking {
        db.memoryDao().insertMemory(memory("bill_sep"))
        store.replace("bill_sep", "bill", 1000, billFacts("4821 7733 09", "20 Sep 2026", "Rs 3,418.50"))
        store.replace("bill_sep", "bill", 1000, billFacts("4821 7733 09", "21 Sep 2026", "Rs 3,418.50"))
        val back = db.factDao().forMemory("bill_sep")
        assertEquals(3, back.size)
        assertEquals("21 Sep 2026", back.single { it.role == "due_date" }.valueText)
    }

    @Test
    fun `a newer bill of the same account ends the validity of the older one and both stay`() = runBlocking {
        db.memoryDao().insertMemory(memory("bill_aug"))
        db.memoryDao().insertMemory(memory("bill_sep"))
        store.replace("bill_aug", "bill", 1000, billFacts("4821 7733 09", "20 Aug 2026", "Rs 2,900.00"), nowMillis = 1)
        val newer = store.replace("bill_sep", "bill", 2000, billFacts("4821 7733 09", "20 Sep 2026", "Rs 3,418.50"), nowMillis = 2)
        val old = db.factDao().forMemory("bill_aug").single { it.role == "due_date" }
        assertEquals(2000L, old.validTo)
        assertEquals(newer.single { it.role == "due_date" }.id, old.supersededBy)
        val current = db.factDao().current("bill", "due_date")
        assertEquals(listOf("20 Sep 2026"), current.map { it.valueText })
        assertEquals("both stay", 6, db.factDao().count())
    }

    @Test
    fun `a bill of another account is not superseded`() = runBlocking {
        db.memoryDao().insertMemory(memory("bill_a"))
        db.memoryDao().insertMemory(memory("bill_b"))
        store.replace("bill_a", "bill", 1000, billFacts("4821 7733 09", "20 Aug 2026", "Rs 2,900.00"))
        store.replace("bill_b", "bill", 2000, billFacts("9911 0042 77", "20 Sep 2026", "Rs 3,418.50"))
        assertEquals(2, db.factDao().current("bill", "due_date").size)
        assertNull(db.factDao().forMemory("bill_a").first().supersededBy)
    }

    @Test
    fun `storing an older document after a newer one supersedes the older document`() = runBlocking {
        db.memoryDao().insertMemory(memory("bill_aug"))
        db.memoryDao().insertMemory(memory("bill_sep"))
        store.replace("bill_sep", "bill", 2000, billFacts("4821 7733 09", "20 Sep 2026", "Rs 3,418.50"))
        store.replace("bill_aug", "bill", 1000, billFacts("4821 7733 09", "20 Aug 2026", "Rs 2,900.00"))
        assertEquals(listOf("20 Sep 2026"), db.factDao().current("bill", "due_date").map { it.valueText })
    }

    @Test
    fun `facts go when their item goes`() = runBlocking {
        db.memoryDao().insertMemory(memory("bill_sep"))
        store.replace("bill_sep", "bill", 1000, billFacts("4821 7733 09", "20 Sep 2026", "Rs 3,418.50"))
        db.memoryDao().deleteMemory("bill_sep")
        assertEquals(0, db.factDao().count())
    }
}
