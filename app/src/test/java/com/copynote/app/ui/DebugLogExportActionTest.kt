package com.copynote.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DebugLogExportActionTest {
    @Test
    fun `debug log export action has a visible user-facing label`() {
        assertEquals("Export app log", DebugLogExportAction.label)
    }

    @Test
    fun `quick access instructions explain the account switching actions`() {
        assertEquals(
            "Pin accounts once, then tap Open, User, or Pass here.",
            QuickAccessPanel.instructions,
        )
    }

    @Test
    fun `search help explains indexed prefix lookup`() {
        assertEquals("Search help", SearchHelpCopy.title)
        assertEquals(
            "Search uses the local account index. Enter the beginning of an account number or username, " +
                "such as 5010 or alice. Use ^120 to jump to the 120th account in sorted order.",
            SearchHelpCopy.message,
        )
    }
}
