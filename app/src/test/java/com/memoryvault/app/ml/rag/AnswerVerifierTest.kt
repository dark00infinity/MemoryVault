package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerVerifierTest {

    private val context = """
        Question: what is my insurance policy number
        [1] (Source: insurance_policy.txt, saved 8 Sep 2026)
        Health insurance policy HDFC-7788. Annual premium Rs 14,200 is due on 6 December 2026 (in 50 days). Covers Deepak and family.
        [2] (Source: flight.txt, saved 11 Oct 2026)
        Indigo flight 6E-512 Delhi to Mumbai, seat 14A, departs 07:15 on 2026-11-16. PNR XJ7K2P.
        [3] (Source: electricity.txt)
        Amount due Rs 1,284.50. Account number 4821 7733.
    """.trimIndent()

    private fun supported(answer: String) = AnswerVerifier.isSupported(answer, context)

    @Test
    fun `values copied from the text are supported`() {
        assertTrue(supported("Your health insurance policy number is HDFC-7788."))
        assertTrue(supported("The premium is Rs 14,200."))
        assertTrue(supported("Your amount due is Rs 1,284.50."))
        assertTrue(supported("You are on seat 14A of flight 6E-512, and your PNR is XJ7K2P."))
        assertTrue(supported("Your account number is 4821 7733."))
    }

    @Test
    fun `the same amount written with or without grouping commas is accepted`() {
        assertTrue(supported("The premium is Rs 14200."))
        assertTrue(AnswerVerifier.isSupported("You paid 9600 rupees.", "Total 9,600 rupees."))
        assertTrue(AnswerVerifier.isSupported("The deposit is Rs 1,00,000.", "Deposit Rs 100000."))
        assertFalse(AnswerVerifier.isSupported("You paid 9,060 rupees.", "Total 9,600 rupees."))
    }

    @Test
    fun `an invented or altered value is rejected`() {
        assertEquals(listOf("HDFC-7787"), AnswerVerifier.unsupportedValues("Your policy number is HDFC-7787.", context))
        assertFalse(supported("The premium is Rs 14,250."))
        assertFalse("two digits swapped", supported("Your amount due is Rs 1,248.50."))
        assertFalse(supported("Your PNR is XJ7K2Q9."))
    }

    @Test
    fun `a reference with changed letters or cut from a longer reference is rejected`() {
        assertFalse(AnswerVerifier.isSupported("Policy ICICI-7788", "Policy HDFC-7788"))
        assertFalse(AnswerVerifier.isSupported("Reference ABC123", "Reference XABC123"))
        assertTrue(AnswerVerifier.isSupported("Policy hdfc-7788", "Policy HDFC-7788"))
    }

    @Test
    fun `an ordinal, a time of day or a unit is the number written another way`() {
        assertTrue(AnswerVerifier.isSupported("Due on 1st December.", "Rent due 1 Dec 2026"))
        assertTrue(AnswerVerifier.isSupported("It is due on the 10th.", "Due date: 10/12/2026"))
        assertTrue(AnswerVerifier.isSupported("Your flight leaves at 7:15am.", "Departs 07:15"))
        assertTrue(AnswerVerifier.isSupported("The file is 5MB.", "Size 5 MB"))
        assertTrue(AnswerVerifier.isSupported("Pay Rs.500 now.", "Amount due Rs 500"))
    }

    @Test
    fun `the number of an ordinal, a time or a unit is still checked`() {
        assertFalse(AnswerVerifier.isSupported("Due on 2nd December.", "Rent due 1 Dec 2026"))
        assertFalse(AnswerVerifier.isSupported("Your flight leaves at 8:15am.", "Departs 07:15"))
        assertFalse(AnswerVerifier.isSupported("The file is 6MB.", "Size 5 MB"))
        assertFalse(AnswerVerifier.isSupported("Pay Rs.600 now.", "Amount due Rs 500"))
    }

    @Test
    fun `a reference with a single letter or a hyphen must match as written`() {
        assertTrue(AnswerVerifier.isSupported("Your seat is 14A.", "Seat 14A"))
        assertFalse(AnswerVerifier.isSupported("Your seat is 14B.", "Seat 14A"))
        assertFalse(AnswerVerifier.isSupported("Your flight is 6X-512.", "Flight 6E-512"))
    }

    @Test
    fun `a sum or other value that was never saved is rejected`() {
        assertFalse(supported("You pay Rs 15,484.50 in total."))
    }

    @Test
    fun `a date written another way is accepted when its numbers are in the text`() {
        assertTrue(supported("Your flight leaves at 7:15 on 16 November 2026."))
        assertTrue(supported("The premium is due on 6 December 2026, in 50 days."))
    }

    @Test
    fun `a wrong time is rejected even when its numbers appear elsewhere in the text`() {
        assertFalse(supported("Your flight leaves at 08:15."))
    }

    @Test
    fun `a single wrong number that appears somewhere else in the text is a known blind spot`() {
        // 7 is in the text (as the hour of 07:15), so "7 December" passes. Catching it needs the
        // value tied to its label, which is what extracted facts are for.
        assertTrue(supported("The premium is due on 7 December 2026."))
    }

    @Test
    fun `text with no values passes whatever it says`() {
        assertTrue(supported("You have a flight from Delhi to Mumbai."))
        assertTrue(supported(""))
    }

    @Test
    fun `sentence punctuation around a value is not part of it`() {
        assertTrue(supported("It is HDFC-7788."))
        assertTrue(supported("(Rs 14,200)"))
        assertTrue(supported("Policy: HDFC-7788, premium: Rs 14,200."))
    }

    @Test
    fun `list numbering is not a value`() {
        assertTrue(supported("1. Health insurance HDFC-7788\n2. Flight 6E-512\n3) Electricity bill"))
    }

    @Test
    fun `values in other scripts are checked the same way`() {
        val hindi = "बीमा पॉलिसी संख्या HDFC-7788 है। प्रीमियम ₹14,200 है।"
        assertTrue(AnswerVerifier.isSupported("आपकी पॉलिसी HDFC-7788 है।", hindi))
        assertFalse(AnswerVerifier.isSupported("आपकी पॉलिसी HDFC-7799 है।", hindi))
    }

    @Test
    fun `an answer is judged against exactly what the model was given`() {
        assertFalse(AnswerVerifier.isSupported("Your policy is HDFC-7788.", "Car insurance with ICICI Lombard, policy IL-55120."))
    }

    @Test
    fun `leading zeros do not matter`() {
        assertTrue(AnswerVerifier.isSupported("It starts at 7:05.", "Starts at 07:05."))
    }

    @Test
    fun `the end or the beginning of a longer number is not that number`() {
        assertFalse(AnswerVerifier.isSupported("You pay Rs 284.", "Total Rs 1,284"))
        assertFalse(AnswerVerifier.isSupported("You pay Rs 128.", "Total Rs 1,284"))
        assertTrue(AnswerVerifier.isSupported("It weighs 5 kg.", "Weight 5kg"))
        assertTrue(AnswerVerifier.isSupported("You pay 500.", "Total Rs.500"))
    }

    @Test
    fun `numbers in another order are a different value`() {
        assertFalse(AnswerVerifier.isSupported("Due 12/10/2026.", "Due 10/12/2026"))
        assertFalse(AnswerVerifier.isSupported("You pay Rs 50.100.", "Total Rs 100.50"))
    }

    @Test
    fun `a whole date written the other way round is accepted`() {
        assertTrue(AnswerVerifier.isSupported("Due 06-12-2026.", "Due 2026-12-06"))
    }

    @Test
    fun `digit groups are compared as whole numbers`() {
        // "28" is not found just because "2" and "8" are.
        assertFalse(AnswerVerifier.isSupported("Due in 28 days.", "Due in 2 days, on the 8th."))
    }
}
