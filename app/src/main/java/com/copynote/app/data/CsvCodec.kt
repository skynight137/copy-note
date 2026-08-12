package com.copynote.app.data

import com.copynote.app.model.Entry

/**
 * RFC 4180 compliant CSV read/write: any value containing a comma, quote, or newline is wrapped in
 * double quotes, with internal quotes doubled. This is what makes separators inside a password
 * safe.
 */
object CsvCodec {

    private val HEADER = listOf("user", "pass", "pinned", "lastUsedAt")

    fun encode(entries: List<Entry>): String {
        val sb = StringBuilder()
        sb.append(HEADER.joinToString(",")).append('\n')
        for (e in entries) {
            sb.append(field(e.user)).append(',')
            sb.append(field(e.pass)).append(',')
            sb.append(e.pinned).append(',')
            sb.append(e.lastUsedAt?.toString() ?: "").append('\n')
        }
        return sb.toString()
    }

    fun decode(text: String): List<Entry> {
        val rows = parseRows(text)
        if (rows.isEmpty()) return emptyList()

        val header = rows.first().map { it.trim().lowercase() }
        val userIdx = header.indexOf("user")
        val passIdx = header.indexOf("pass")
        val pinnedIdx = header.indexOf("pinned")
        val lastUsedIdx = header.indexOf("lastusedat")
        if (userIdx < 0 || passIdx < 0) return emptyList()

        return rows
            .drop(1)
            .filter { row -> row.any { it.isNotBlank() } }
            .map { row ->
                Entry(
                    user = row.getOrElse(userIdx) { "" },
                    pass = row.getOrElse(passIdx) { "" },
                    pinned =
                        pinnedIdx
                            .takeIf { it >= 0 }
                            ?.let { row.getOrNull(it)?.toBooleanStrictOrNull() } ?: false,
                    lastUsedAt =
                        lastUsedIdx.takeIf { it >= 0 }?.let { row.getOrNull(it)?.toLongOrNull() },
                )
            }
    }

    /**
     * Minimal RFC 4180 state-machine parser: handles quoted fields with embedded commas/newlines
     * and doubled ("") quotes.
     */
    private fun parseRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var field = StringBuilder()
        var row = mutableListOf<String>()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        row.add(field.toString())
                        field = StringBuilder()
                    }
                    '\n' -> {
                        row.add(field.toString())
                        field = StringBuilder()
                        rows.add(row)
                        row = mutableListOf()
                    }
                    '\r' -> Unit
                    else -> field.append(c)
                }
            }
            i++
        }
        if (inQuotes) return emptyList()
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            rows.add(row)
        }
        return rows
    }

    private fun field(value: String): String {
        return if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }
}
