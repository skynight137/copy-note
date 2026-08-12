package com.copynote.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DebugLogExportActionTest {
    @Test
    fun `debug log export action has a visible user-facing label`() {
        assertEquals("Export app log", DebugLogExportAction.label)
    }
}
