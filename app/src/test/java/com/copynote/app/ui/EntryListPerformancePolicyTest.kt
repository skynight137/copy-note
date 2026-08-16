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
    fun `prefetch boundary changes only when threshold is crossed`() {
        assertFalse(isWithinPrefetchBoundary(lastVisibleIndex = 39, rowCount = 50))
        assertTrue(isWithinPrefetchBoundary(lastVisibleIndex = 40, rowCount = 50))
        assertTrue(isWithinPrefetchBoundary(lastVisibleIndex = 49, rowCount = 50))
    }

    @Test
    fun `prefetch boundary rejects empty and negative positions`() {
        assertFalse(isWithinPrefetchBoundary(lastVisibleIndex = -1, rowCount = 50))
        assertFalse(isWithinPrefetchBoundary(lastVisibleIndex = 0, rowCount = 0))
    }

    @Test
    fun `search and quick access copy describe the bounded account flow`() {
        assertEquals("Search...", SearchCopy.searchLabel)
        assertEquals(
            "Pin accounts once, then tap Open, User, or Pass here.",
            QuickAccessPanel.instructions,
        )
    }
}
