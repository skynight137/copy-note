package com.copynote.app.data

import com.copynote.app.model.Entry
import java.io.PushbackReader
import java.io.Reader
import java.util.Locale

/**
 * RFC 4180 compliant CSV read/write: any value containing a comma, quote, or newline is wrapped in
 * double quotes, with internal quotes doubled. This is what makes separators inside a password
 * safe.
 */
object CsvCodec {

    private val HEADER = listOf("user", "pass", "pinned", "lastUsedAt")
    private val SUPPORTED_HEADERS = HEADER.map { it.lowercase(Locale.ROOT) }.toSet()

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

    fun decode(text: String): List<Entry> = runCatching {
        decodePreview(text).entries
    }
        .getOrDefault(emptyList())

    fun decodeValidated(text: String): List<Entry> {
        BackupImportLimits.validateDocument(text)
        val preview = decodePreview(text)
        preview.invalidRows.firstOrNull()?.let { row ->
            val issue = row.issue ?: error("invalid CSV row is missing a validation issue")
            throw BackupImportValidationException(issue.reason, issue)
        }
        return validateEntries(preview.entries)
    }

    fun decodePreview(text: String): BackupImportPreview {
        BackupImportLimits.validateDocument(text)
        if (text.isBlank()) {
            throw BackupImportValidationException(BackupImportValidationReason.EMPTY_BACKUP)
        }
        val parsedRows = parseRows(text.reader())
        val headerRow =
            parsedRows.firstOrNull { it.fields.any(String::isNotBlank) }
                ?: throw BackupImportValidationException(BackupImportValidationReason.EMPTY_BACKUP)
        if (headerRow.malformed) {
            throw BackupImportValidationException(
                BackupImportValidationReason.MALFORMED_ROW,
                BackupImportIssue(
                    rowNumber = headerRow.rowNumber,
                    reason = BackupImportValidationReason.MALFORMED_ROW,
                ),
            )
        }
        val header = headerRow.fields.map { it.trim().lowercase(Locale.ROOT) }
        val blankHeader = header.firstOrNull(String::isBlank)
        if (blankHeader != null) {
            throw BackupImportValidationException(
                BackupImportValidationReason.BLANK_HEADER,
                BackupImportIssue(
                    rowNumber = headerRow.rowNumber,
                    column = blankHeader,
                    reason = BackupImportValidationReason.BLANK_HEADER,
                ),
            )
        }
        val duplicateHeader =
            header.groupingBy { it }.eachCount().entries.firstOrNull { it.value > 1 }
        if (duplicateHeader != null) {
            throw BackupImportValidationException(
                BackupImportValidationReason.DUPLICATE_HEADER,
                BackupImportIssue(
                    rowNumber = headerRow.rowNumber,
                    column = duplicateHeader.key,
                    reason = BackupImportValidationReason.DUPLICATE_HEADER,
                ),
            )
        }
        if ("user" !in header || "pass" !in header) {
            val missingColumn = if ("user" !in header) "user" else "pass"
            throw BackupImportValidationException(
                BackupImportValidationReason.MISSING_REQUIRED_HEADER,
                BackupImportIssue(
                    rowNumber = headerRow.rowNumber,
                    column = missingColumn,
                    reason = BackupImportValidationReason.MISSING_REQUIRED_HEADER,
                ),
            )
        }
        val unsupportedHeader = header.firstOrNull { it.isNotBlank() && it !in SUPPORTED_HEADERS }
        if (unsupportedHeader != null) {
            throw BackupImportValidationException(
                BackupImportValidationReason.UNSUPPORTED_HEADER,
                BackupImportIssue(
                    rowNumber = headerRow.rowNumber,
                    column = unsupportedHeader,
                    reason = BackupImportValidationReason.UNSUPPORTED_HEADER,
                ),
            )
        }

        val userIndex = header.indexOf("user")
        val passIndex = header.indexOf("pass")
        val pinnedIndex = header.indexOf("pinned")
        val lastUsedIndex = header.indexOf("lastusedat")
        val dataRows =
            parsedRows
                .dropWhile { it !== headerRow }
                .drop(1)
                .filter { it.fields.any(String::isNotBlank) || it.malformed }
        if (dataRows.isEmpty()) {
            throw BackupImportValidationException(BackupImportValidationReason.EMPTY_BACKUP)
        }

        val rows = dataRows.map { row ->
            val issue =
                when {
                    row.malformed ->
                        BackupImportIssue(
                            rowNumber = row.rowNumber,
                            reason = BackupImportValidationReason.MALFORMED_ROW,
                        )
                    row.fields.size != header.size ->
                        BackupImportIssue(
                            rowNumber = row.rowNumber,
                            column = "columns",
                            reason = BackupImportValidationReason.MALFORMED_ROW,
                        )
                    row.fields[userIndex].isBlank() ->
                        BackupImportIssue(
                            rowNumber = row.rowNumber,
                            column = "user",
                            reason = BackupImportValidationReason.BLANK_REQUIRED_FIELD,
                        )
                    row.fields[passIndex].isBlank() ->
                        BackupImportIssue(
                            rowNumber = row.rowNumber,
                            column = "pass",
                            reason = BackupImportValidationReason.BLANK_REQUIRED_FIELD,
                        )
                    pinnedIndex >= 0 &&
                        row.fields[pinnedIndex].isNotBlank() &&
                        row.fields[pinnedIndex].toBooleanStrictOrNull() == null ->
                        BackupImportIssue(
                            rowNumber = row.rowNumber,
                            column = "pinned",
                            reason = BackupImportValidationReason.MALFORMED_ROW,
                        )
                    lastUsedIndex >= 0 &&
                        row.fields[lastUsedIndex].isNotBlank() &&
                        row.fields[lastUsedIndex].toLongOrNull() == null ->
                        BackupImportIssue(
                            rowNumber = row.rowNumber,
                            column = "lastUsedAt",
                            reason = BackupImportValidationReason.MALFORMED_ROW,
                        )
                    else -> null
                }
            BackupImportRow(
                rowNumber = row.rowNumber,
                entry =
                    if (issue == null) {
                        Entry(
                            user = row.fields[userIndex],
                            pass = row.fields[passIndex],
                            pinned =
                                pinnedIndex
                                    .takeIf { it >= 0 }
                                    ?.let { row.fields[it].toBooleanStrictOrNull() } ?: false,
                            lastUsedAt =
                                lastUsedIndex
                                    .takeIf { it >= 0 }
                                    ?.let { row.fields[it].toLongOrNull() },
                        )
                    } else {
                        null
                    },
                issue = issue,
            )
        }
        return BackupImportPreview.fromRows(rows, currentCount = 0)
    }

    fun decode(reader: Reader): Sequence<Entry> =
        decodeValidated(BackupImportLimits.readText(reader)).asSequence()

    /**
     * Minimal RFC 4180 state-machine parser: handles quoted fields with embedded commas/newlines
     * and doubled ("") quotes.
     */
    private data class ParsedRow(
        val rowNumber: Int,
        val fields: List<String>,
        val malformed: Boolean = false,
    )

    private fun parseRows(reader: Reader): List<ParsedRow> {
        val rows = mutableListOf<ParsedRow>()
        var field = StringBuilder()
        var row = mutableListOf<String>()
        var inQuotes = false
        var closedQuote = false
        var malformed = false
        var lineNumber = 1
        var rowNumber = 1
        val input = PushbackReader(reader.buffered(), 1)
        var value = input.read()

        fun addRow(parsedRow: ParsedRow) {
            if (rows.size >= BackupImportLimits.MAX_ROWS) {
                throw BackupImportValidationException(
                    BackupImportValidationReason.TOO_MANY_ROWS,
                    BackupImportIssue(
                        rowNumber = parsedRow.rowNumber,
                        reason = BackupImportValidationReason.TOO_MANY_ROWS,
                    ),
                )
            }
            rows += parsedRow
        }

        while (value >= 0) {
            val c = value.toChar()
            if (inQuotes) {
                if (c == '"') {
                    val next = input.read()
                    if (next == '"'.code) {
                        field.append('"')
                    } else {
                        inQuotes = false
                        closedQuote = true
                        if (next >= 0) {
                            input.unread(next)
                        }
                    }
                } else {
                    field.append(c)
                    if (c == '\n') lineNumber += 1
                }
            } else {
                when (c) {
                    '"' -> {
                        if (closedQuote || field.isNotEmpty()) {
                            malformed = true
                            field.append(c)
                        } else {
                            inQuotes = true
                            closedQuote = false
                        }
                    }
                    ',' -> {
                        row.add(field.toString())
                        field = StringBuilder()
                        closedQuote = false
                    }
                    '\n' -> {
                        row.add(field.toString())
                        field = StringBuilder()
                        addRow(
                            ParsedRow(
                                rowNumber = rowNumber,
                                fields = row,
                                malformed = malformed,
                            )
                        )
                        row = mutableListOf()
                        lineNumber += 1
                        rowNumber = lineNumber
                        closedQuote = false
                        malformed = false
                    }
                    '\r' -> Unit
                    else -> {
                        if (closedQuote) {
                            if (!c.isWhitespace()) {
                                malformed = true
                                field.append(c)
                            }
                        } else {
                            field.append(c)
                        }
                    }
                }
            }
            value = input.read()
        }
        if (inQuotes) {
            row.add(field.toString())
            addRow(ParsedRow(rowNumber = rowNumber, fields = row, malformed = true))
            return rows
        }
        if (field.isNotEmpty() || row.isNotEmpty() || closedQuote) {
            row.add(field.toString())
            addRow(
                ParsedRow(
                    rowNumber = rowNumber,
                    fields = row,
                    malformed = malformed,
                )
            )
        }
        return rows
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
