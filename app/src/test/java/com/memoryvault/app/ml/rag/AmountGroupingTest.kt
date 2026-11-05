package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AmountGroupingTest {

    private val statement = "02 Aug RENT ARJUN SHARMA 17,500.00 56,875.67\nSum insured Rs 10,00,000. Ref HL-884210, 12:30, 20 Sep 2026, items 1,2"

    @Test
    fun `grouped amounts lose their commas and nothing else changes`() {
        assertEquals(
            "02 Aug RENT ARJUN SHARMA 17500.00 56875.67\nSum insured Rs 1000000. Ref HL-884210, 12:30, 20 Sep 2026, items 1,2",
            AmountGrouping.ungroup(statement),
        )
        assertEquals("Total 1234567.89 due", AmountGrouping.ungroup("Total 1,234,567.89 due"))
    }

    @Test
    fun `the answer is grouped again in the phone's way, only for amounts that were grouped`() {
        val answer = "You paid Rs 17500.00 in 2026; the sum insured is Rs 1000000 and your PIN is 4821."
        assertEquals(
            "You paid Rs 17,500.00 in 2026; the sum insured is Rs 1,000,000 and your PIN is 4821.",
            AmountGrouping.regroup(answer, statement, Locale.US),
        )
        assertEquals(
            "You paid Rs 17,500.00 in 2026; the sum insured is Rs 10,00,000 and your PIN is 4821.",
            AmountGrouping.regroup(answer, statement, Locale.forLanguageTag("en-IN")),
        )
        assertEquals("Rs 17.500,00", AmountGrouping.regroup("Rs 17500.00", statement, Locale.GERMANY))
    }

    @Test
    fun `an answer that still has its commas is left alone`() {
        assertEquals("Rs 17,500.00", AmountGrouping.regroup("Rs 17,500.00", statement, Locale.US))
    }
}
