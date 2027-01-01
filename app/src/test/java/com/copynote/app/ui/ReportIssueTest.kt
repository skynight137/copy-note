package com.copynote.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ReportIssueTest {
    @Test
    fun `report issue url opens the bug form with environment prefilled`() {
        assertEquals(
            "https://github.com/xi-mobiles/copy-note/issues/new" +
                "?template=bug_report.yml" +
                "&environment=Copy%20Note%201.1.6%0ADevice%3A%20Redmi%20Note%209%0AAndroid%3A%2012",
            ReportIssue.url(
                versionName = "1.1.6",
                device = "Redmi Note 9",
                androidVersion = "12",
            ),
        )
    }

    @Test
    fun `report issue action has a visible user-facing label`() {
        assertEquals("Report Issues", ReportIssue.label)
    }
}
