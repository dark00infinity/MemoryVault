package com.memoryvault.app.ml.rag

import org.junit.Assert.assertEquals
import org.junit.Test

class TokenEstimateTest {

    @Test
    fun `digits count as one token each and other characters as a third`() {
        assertEquals(10, TokenEstimate.of("1234567890"))
        assertEquals(3, TokenEstimate.of("abcdefghi"))
    }
}
