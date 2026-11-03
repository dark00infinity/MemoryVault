package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.domain.model.Chunk
import org.junit.Assert.assertEquals
import org.junit.Test

class RecencyOrderTest {

    private val septemberBill = chunk(
        "sep",
        "Indraprastha Gas (IGL) Bill date 1,154.03 Aug 22, 2025 28 Sept 2025, 2:41 pm Bill number 150004240992 " +
            "Account holder Vinod Kakkar Completed Share 1,154.03 paid Due date Sep 12, 2025 Bill period NA BP Number 5000177000",
    )
    private val mayBill = chunk(
        "may",
        "Indraprastha Gas (IGL) Bill date 842.15 Apr 29, 2026 5 May 2026, 9:21 pm Bill number 190003090768 " +
            "Account holder Vinod Kakkar Completed Due date May 20, 2026 Bill period NA BP number 5000177000 842.15 paid",
    )
    private val unrelated = chunk("race", "Marathon registration confirmed for the 21 km run on Sunday morning")
    private val savedAt = mapOf("sep" to 100L, "may" to 200L, "race" to 300L)

    private fun chunk(file: String, text: String) = Chunk(text = text, fileId = file, chunkIndex = 0)

    @Test
    fun newerBillComesFirstWhenTheOlderWasRankedHigher() {
        val ordered = RecencyOrder.newestFirst(listOf(septemberBill, mayBill), savedAt)
        assertEquals(listOf("may", "sep"), ordered.map { it.fileId })
    }

    @Test
    fun anItemOfAnotherKindKeepsItsPlace() {
        val ordered = RecencyOrder.newestFirst(listOf(septemberBill, unrelated, mayBill), savedAt)
        assertEquals(listOf("may", "race", "sep"), ordered.map { it.fileId })
    }

    @Test
    fun aNewerUnrelatedItemDoesNotJumpTheBestMatch() {
        val ordered = RecencyOrder.newestFirst(listOf(septemberBill, unrelated), savedAt)
        assertEquals(listOf("sep", "race"), ordered.map { it.fileId })
    }

    @Test
    fun singleChunkIsUnchanged() {
        assertEquals(listOf(mayBill), RecencyOrder.newestFirst(listOf(mayBill), savedAt))
    }

    @Test
    fun newestBillWinsTheNoModelPassage() {
        val ordered = RecencyOrder.newestFirst(listOf(septemberBill, mayBill), savedAt)
        val passage = ExtractiveAnswerer.bestPassage(listOf("gas", "bill"), ordered)
        assert(passage!!.contains("842.15")) { passage }
    }
}
