package com.copynote.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryListPerformancePolicyTest {
    @Test
    fun `prefetch starts only near the end when another page is available`() {
        assertTrue(
            shouldPrefetchNextPage(
                lastVisibleIndex = 41,
                rowCount = 50,
                hasNext = true,
                isLoading = false,
            )
        )
        assertFalse(
            shouldPrefetchNextPage(
                lastVisibleIndex = 39,
                rowCount = 50,
                hasNext = true,
                isLoading = false,
            )
        )
    }

    @Test
    fun `prefetch does not retry while loading or after the final page`() {
        assertFalse(
            shouldPrefetchNextPage(
                lastVisibleIndex = 49,
                rowCount = 50,
                hasNext = true,
                isLoading = true,
            )
        )
        assertFalse(
            shouldPrefetchNextPage(
                lastVisibleIndex = 49,
                rowCount = 50,
                hasNext = false,
                isLoading = false,
            )
        )
    }

    @Test
    fun `search and quick access copy describe the bounded account flow`() {
        assertEquals("Search account number or username", SearchCopy.searchLabel)
        assertEquals(
            "Pin accounts once, then tap Open, User, or Pass here.",
            QuickAccessPanel.instructions,
        )
    }
}
