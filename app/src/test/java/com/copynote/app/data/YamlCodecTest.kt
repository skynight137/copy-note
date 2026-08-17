package com.copynote.app.data

import com.copynote.app.model.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YamlCodecTest {

    @Test
    fun `empty list encodes to empty document`() {
        assertEquals("", YamlCodec.encode(emptyList()))
        assertTrue(YamlCodec.decode("").isEmpty())
    }

    @Test
    fun `round trips quoted values and metadata`() {
        val entries =
            listOf(
                Entry(
                    user = "alice,admin@example.test",
                    pass = "quote \" pipe | slash \\",
                    pinned = true,
                    lastUsedAt = 1_725_000_000_123,
                ),
                Entry(
                    user = "bob@example.test",
                    pass = "plain password",
                    pinned = false,
                    lastUsedAt = null,
                ),
            )

        val decoded = YamlCodec.decode(YamlCodec.encode(entries))

        assertEquals(entries.map(::withoutId), decoded.map(::withoutId))
    }

    @Test
    fun `ignores blank lines and comments`() {
        val yaml =
            """
            # exported entries

            - user: "alice@example.test"
              pass: "secret"
              pinned: true
              lastUsedAt: null

            """
                .trimIndent()

        val entries = YamlCodec.decode(yaml)

        assertEquals(
            listOf(Entry(user = "alice@example.test", pass = "secret", pinned = true))
                .map(::withoutId),
            entries.map(::withoutId),
        )
    }

    @Test
    fun `validated decode rejects empty and incomplete backups`() {
        val emptyFailure = runCatching { YamlCodec.decodeValidated("") }.exceptionOrNull()
        val incompleteFailure =
            runCatching {
                    YamlCodec.decodeValidated(
                        """
                        - user: "alice@example.test"
                        """
                            .trimIndent()
                    )
                }
                .exceptionOrNull()

        assertEquals(
            BackupImportValidationReason.EMPTY_BACKUP,
            (emptyFailure as BackupImportValidationException).reason,
        )
        assertEquals(
            BackupImportValidationReason.BLANK_REQUIRED_FIELD,
            (incompleteFailure as BackupImportValidationException).reason,
        )
    }

    @Test
    fun `preview rejects a document over the byte ceiling`() {
        val oversized =
            "- user: \"${"a".repeat(BackupImportLimits.MAX_DOCUMENT_BYTES)}\"\n" +
                "  pass: \"secret\"\n"

        val failure = runCatching { YamlCodec.decodePreview(oversized) }.exceptionOrNull()

        assertEquals(
            BackupImportValidationReason.DOCUMENT_TOO_LARGE,
            (failure as BackupImportValidationException).reason,
        )
    }

    @Test
    fun `preview rejects a document over the row ceiling`() {
        val oversized = buildString {
            repeat(BackupImportLimits.MAX_ROWS + 1) { index ->
                append("- user: \"user-$index\"\n")
                append("  pass: \"secret\"\n")
            }
        }

        val failure = runCatching { YamlCodec.decodePreview(oversized) }.exceptionOrNull()

        assertEquals(
            BackupImportValidationReason.TOO_MANY_ROWS,
            (failure as BackupImportValidationException).reason,
        )
    }

    @Test
    fun `validated decode rejects truncated legacy yaml`() {
        val failure =
            runCatching {
                    YamlCodec.decodeValidated(
                        """
                        - user: "alice@example.test"
                          pass: "secret"
                        - user: "truncated@example.test
                          pass: "lost"
                        """
                            .trimIndent()
                    )
                }
                .exceptionOrNull()

        assertEquals(
            BackupImportValidationReason.MALFORMED_ROW,
            (failure as BackupImportValidationException).reason,
        )
    }

    @Test
    fun `preview excludes malformed quoted and blank credential rows`() {
        val preview =
            YamlCodec.decodePreview(
                """
                - user: "valid@example.test"
                  pass: "valid-secret"
                - user: "broken@example.test
                  pass: "broken-secret"
                - user: ""
                  pass: "blank-secret"
                """
                    .trimIndent()
            )

        assertEquals(listOf("valid@example.test"), preview.entries.map { it.user })
        assertEquals(2, preview.invalidRows.size)
        assertEquals(
            BackupImportValidationReason.MALFORMED_ROW,
            preview.invalidRows[0].issue?.reason,
        )
        assertEquals(
            BackupImportValidationReason.BLANK_REQUIRED_FIELD,
            preview.invalidRows[1].issue?.reason,
        )
        assertFalse(preview.summary.contains("valid-secret"))
        assertFalse(preview.summary.contains("broken-secret"))
        assertFalse(preview.summary.contains("blank-secret"))
    }

    @Test
    fun `preview reports counts without exposing passwords`() {
        val preview =
            BackupImportPreview.fromEntries(
                entries =
                    YamlCodec.decodeValidated(
                        """
                        - user: "Alice@example.test"
                          pass: "first-secret"
                        - user: "alice@example.test"
                          pass: "second-secret"
                        """
                            .trimIndent()
                    ),
                currentCount = 3,
            )

        assertEquals(2, preview.importCount)
        assertEquals(1, preview.duplicateUserCount)
        assertEquals(3, preview.currentCount)
        assertEquals(5, preview.mergeResultCount)
        assertFalse(preview.summary.contains("first-secret"))
        assertFalse(preview.summary.contains("second-secret"))
    }

    private fun withoutId(entry: Entry): Entry = entry.copy(id = "ignored")
}
