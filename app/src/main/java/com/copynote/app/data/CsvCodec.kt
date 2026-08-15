package com.copynote.app.data

import com.copynote.app.model.Entry
import java.io.PushbackReader
import java.io.Reader

/**
 * RFC 4180 compliant CSV read/write: any value containing a comma, quote, or newline is wrapped in
 * double quotes, with internal quotes doubled. This is what makes separators inside a password
 * safe.
 */
object CsvCodec {

    private val HEADER = listOf("user", "pass", "pinned", "lastUsedAt")

    fun encode(entries: List<Entry>): String {
        return buildString { encode(entries.asSequence(), this) }
    }

    fun encode(entries: Sequence<Entry>, sink: Appendable) {
        sink.append(HEADER.joinToString(",")).append('\n')
        entries.forEach { entry ->
            sink.append(field(entry.user)).append(',')
            sink.append(field(entry.pass)).append(',')
            sink.append(entry.pinned.toString()).append(',')
            sink.append(entry.lastUsedAt?.toString() ?: "").append('\n')
        }
    }

    fun decode(text: String): List<Entry> = decode(text.reader()).toList()

    fun decodeValidated(text: String): List<Entry> {
        if (text.isBlank()) {
            throw BackupImportValidationException(BackupImportValidationReason.EMPTY_BACKUP)
        }
        val header =
            text
                .lineSequence()
                .firstOrNull { it.isNotBlank() }
                ?.split(',')
                ?.map {
                    it.trim().lowercase()
                }
                ?: throw BackupImportValidationException(BackupImportValidationReason.EMPTY_BACKUP)
        if ("user" !in header || "pass" !in header) {
            throw BackupImportValidationException(
                BackupImportValidationReason.MISSING_REQUIRED_HEADER
            )
        }
        val entries = decode(text)
        val hasDataRows = text.lineSequence().drop(1).any { it.isNotBlank() }
        if (hasDataRows && entries.isEmpty()) {
            throw BackupImportValidationException(BackupImportValidationReason.MALFORMED_ROW)
        }
        return validateEntries(entries)
    }

    fun decode(reader: Reader): Sequence<Entry> {
        val rows = parseRows(reader)
        return sequence {
            val iterator = rows.iterator()
            if (!iterator.hasNext()) return@sequence
            val header = iterator.next().map { it.trim().lowercase() }
            val userIdx = header.indexOf("user")
            val passIdx = header.indexOf("pass")
            val pinnedIdx = header.indexOf("pinned")
            val lastUsedIdx = header.indexOf("lastusedat")
            if (userIdx < 0 || passIdx < 0) return@sequence

            while (iterator.hasNext()) {
                val row = iterator.next()
                if (row.any { it.isNotBlank() }) {
                    yield(
                        Entry(
                            user = row.getOrElse(userIdx) { "" },
                            pass = row.getOrElse(passIdx) { "" },
                            pinned =
                                pinnedIdx
                                    .takeIf { it >= 0 }
                                    ?.let { row.getOrNull(it)?.toBooleanStrictOrNull() } ?: false,
                            lastUsedAt =
                                lastUsedIdx
                                    .takeIf { it >= 0 }
                                    ?.let {
                                        row.getOrNull(it)?.toLongOrNull()
                                    },
                        )
                    )
                }
            }
        }
    }

    /**
     * Minimal RFC 4180 state-machine parser: handles quoted fields with embedded commas/newlines
     * and doubled ("") quotes.
     */
    private fun parseRows(reader: Reader): Sequence<List<String>> = sequence {
        var field = StringBuilder()
        var row = mutableListOf<String>()
        var inQuotes = false
        val input = PushbackReader(reader.buffered(), 1)
        var value = input.read()
        while (value >= 0) {
            val c = value.toChar()
            if (inQuotes) {
                if (c == '"') {
                    val next = input.read()
                    if (next == '"'.code) {
                        field.append('"')
                    } else {
                        inQuotes = false
                        if (next >= 0) {
                            input.unread(next)
                        }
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
                        yield(row)
                        row = mutableListOf()
                    }
                    '\r' -> Unit
                    else -> field.append(c)
                }
            }
            value = input.read()
        }
        if (inQuotes) return@sequence
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            yield(row)
        }
    }

    @Suppress("unused")
    private fun parseRowsLegacy(text: String): List<List<String>> {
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
