package com.memoryvault.app.feature_home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchViewModelTest {

    @Test
    fun `standard not found reply is detected`() {
        assertTrue(SearchViewModel.isNotFoundAnswer("I couldn't find this information in your stored memories."))
        assertTrue(SearchViewModel.isNotFoundAnswer("  i couldn't find this information"))
        assertTrue(SearchViewModel.isNotFoundAnswer("Nothing was saved on 5 Oct 2026."))
    }

    @Test
    fun `real answers are not treated as not found`() {
        assertFalse(SearchViewModel.isNotFoundAnswer("Amount due: Rs 1,284.50."))
        assertFalse(SearchViewModel.isNotFoundAnswer(""))
    }
}
