package com.copynote.app.data

import com.copynote.app.model.Entry
import org.junit.Assert.assertEquals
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

    private fun withoutId(entry: Entry): Entry = entry.copy(id = "ignored")
}
