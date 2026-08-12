package com.copynote.app.data

import com.copynote.app.model.Entry
import org.junit.Assert.assertEquals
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

    private fun withoutId(entry: Entry): Entry = entry.copy(id = "ignored")
}
