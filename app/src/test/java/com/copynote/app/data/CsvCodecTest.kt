package com.copynote.app.data

import com.copynote.app.model.Entry
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvCodecTest {

    @Test
    fun `round trips commas quotes newlines and metadata`() {
        val entries =
            listOf(
                Entry(
                    user = "alice,admin@example.test",
                    pass = "quote \" and newline\nsecond line",
                    pinned = true,
                    lastUsedAt = 1_725_000_000_123,
                ),
                Entry(user = "bob@example.test", pass = "pipe | slash \\"),
            )

        val decoded = CsvCodec.decode(CsvCodec.encode(entries))

        assertEquals(entries.map(::withoutId), decoded.map(::withoutId))
    }

    @Test
    fun `accepts CRLF and reordered columns`() {
        val csv =
            """
            lastUsedAt,user,pass,pinned
            1725000000123,"alice,admin@example.test","secret",true
            ,bob@example.test,"plain",false
            """
                .trimIndent()
                .replace("\n", "\r\n")

        val entries = CsvCodec.decode(csv)

        assertEquals(
            listOf(
                    Entry(
                        user = "alice,admin@example.test",
                        pass = "secret",
                        pinned = true,
                        lastUsedAt = 1_725_000_000_123,
                    ),
                    Entry(user = "bob@example.test", pass = "plain"),
                )
                .map(::withoutId),
            entries.map(::withoutId),
        )
    }

    @Test
    fun `allows missing optional columns`() {
        val entries =
            CsvCodec.decode(
                """
                user,pass
                alice@example.test,secret
                """
                    .trimIndent()
            )

        assertEquals(
            listOf(Entry(user = "alice@example.test", pass = "secret")).map(::withoutId),
            entries.map(::withoutId),
        )
    }

    @Test
    fun `rejects missing required headers`() {
        assertTrue(
            CsvCodec.decode(
                    """
                    username,password
                    alice@example.test,secret
                    """
                        .trimIndent()
                )
                .isEmpty()
        )
    }

    @Test
    fun `rejects unclosed quoted fields instead of inventing an entry`() {
        assertTrue(
            CsvCodec.decode(
                    """
                    user,pass
                    "alice@example.test,secret
                    """
                        .trimIndent()
                )
                .isEmpty()
        )
    }

    @Test
    fun `preview rejects quotes embedded in an unquoted field`() {
        val preview =
            CsvCodec.decodePreview(
                """
                user,pass
                alice"example.test,secret
                bob@example.test,valid
                """
                    .trimIndent()
            )

        assertEquals(listOf("bob@example.test"), preview.entries.map { it.user })
        assertEquals(1, preview.invalidRows.size)
        assertEquals(
            BackupImportValidationReason.MALFORMED_ROW,
            preview.invalidRows.single().issue?.reason,
        )
    }

    @Test
    fun `validated decode rejects missing headers malformed rows and blank credentials`() {
        val missingHeaderFailure =
            runCatching {
                    CsvCodec.decodeValidated(
                        """
                        username,password
                        alice@example.test,secret
                        """
                            .trimIndent()
                    )
                }
                .exceptionOrNull()
        val malformedFailure =
            runCatching {
                    CsvCodec.decodeValidated(
                        """
                        user,pass
                        "alice@example.test,secret
                        """
                            .trimIndent()
                    )
                }
                .exceptionOrNull()
        val blankFailure =
            runCatching {
                    CsvCodec.decodeValidated(
                        """
                        user,pass
                        alice@example.test,
                        """
                            .trimIndent()
                    )
                }
                .exceptionOrNull()

        assertEquals(
            BackupImportValidationReason.MISSING_REQUIRED_HEADER,
            (missingHeaderFailure as BackupImportValidationException).reason,
        )
        assertEquals(
            BackupImportValidationReason.MALFORMED_ROW,
            (malformedFailure as BackupImportValidationException).reason,
        )
        assertEquals(
            BackupImportValidationReason.BLANK_REQUIRED_FIELD,
            (blankFailure as BackupImportValidationException).reason,
        )
    }

    @Test
    fun `preview retains valid rows and explains malformed rows without exposing passwords`() {
        val preview =
            CsvCodec.decodePreview(
                """
                user,pass
                alice@example.test,first-secret
                bob@example.test,
                user,,,
                """
                    .trimIndent()
            )

        assertEquals(listOf("alice@example.test"), preview.entries.map { it.user })
        assertEquals(2, preview.invalidRows.size)
        assertEquals(3, preview.invalidRows[0].rowNumber)
        assertEquals(4, preview.invalidRows[1].rowNumber)
        assertEquals("pass", preview.invalidRows[0].issue?.column)
        assertEquals(
            BackupImportValidationReason.MALFORMED_ROW,
            preview.invalidRows[1].issue?.reason,
        )
        assertFalse(preview.summary.contains("first-secret"))
    }

    @Test
    fun `preview reports missing required header without a storage error`() {
        val failure =
            runCatching {
                    CsvCodec.decodePreview(
                        """
                        username,password
                        alice@example.test,secret
                        """
                            .trimIndent()
                    )
                }
                .exceptionOrNull() as BackupImportValidationException

        assertEquals(BackupImportValidationReason.MISSING_REQUIRED_HEADER, failure.reason)
        assertEquals("user", failure.issue?.column)
    }

    @Test
    fun `rejects duplicate headers`() {
        val failure =
            runCatching {
                    CsvCodec.decodeValidated(
                        """
                        user,pass,user
                        alice@example.test,secret,alice@example.test
                        """
                            .trimIndent()
                    )
                }
                .exceptionOrNull()

        assertEquals(
            BackupImportValidationReason.DUPLICATE_HEADER,
            (failure as BackupImportValidationException).reason,
        )
    }

    @Test
    fun `rejects blank headers`() {
        val failure =
            runCatching {
                    CsvCodec.decodeValidated(
                        """
                        user,,pass
                        alice@example.test,ignored,secret
                        """
                            .trimIndent()
                    )
                }
                .exceptionOrNull()

        assertEquals(
            BackupImportValidationReason.BLANK_HEADER,
            (failure as BackupImportValidationException).reason,
        )
    }

    @Test
    fun `header matching is locale independent`() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale("tr", "TR"))
        try {
            val entries =
                CsvCodec.decodeValidated(
                    """
                    USER,PASS
                    alice@example.test,secret
                    """
                        .trimIndent()
                )

            assertEquals(listOf("alice@example.test"), entries.map { it.user })
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `preview rejects a document over the byte ceiling`() {
        val oversized =
            "user,pass\nalice@example.test,${"a".repeat(BackupImportLimits.MAX_DOCUMENT_BYTES)}"

        val failure = runCatching { CsvCodec.decodePreview(oversized) }.exceptionOrNull()

        assertEquals(
            BackupImportValidationReason.DOCUMENT_TOO_LARGE,
            (failure as BackupImportValidationException).reason,
        )
    }

    @Test
    fun `preview rejects a document over the row ceiling`() {
        val oversized = buildString {
            append("user,pass\n")
            repeat(BackupImportLimits.MAX_ROWS + 1) { index ->
                append("user-$index,secret\n")
            }
        }

        val failure = runCatching { CsvCodec.decodePreview(oversized) }.exceptionOrNull()

        assertEquals(
            BackupImportValidationReason.TOO_MANY_ROWS,
            (failure as BackupImportValidationException).reason,
        )
    }

    private fun withoutId(entry: Entry): Entry = entry.copy(id = "ignored")
}
