package com.copynote.app.data

import com.copynote.app.model.Entry
import java.io.Reader

/**
 * Reads/writes entries as a YAML list of mappings:
 * - user: alice@example.com pass: "Xk9|2aZ!" pinned: true lastUsedAt: 1699999999999
 *
 * NOTE: this is a small, focused parser for exactly this shape (list of flat mappings with quoted
 * scalar values) — not a general-purpose YAML implementation. It safely round-trips any character
 * in user/pass because values are always double-quoted with backslash-escaping.
 */
object YamlCodec {

    fun encode(entries: List<Entry>): String {
        return buildString { encode(entries.asSequence(), this) }
    }

    fun encode(entries: Sequence<Entry>, sink: Appendable) {
        entries.forEach { entry ->
            sink.append("- user: ").append(quote(entry.user)).append('\n')
            sink.append("  pass: ").append(quote(entry.pass)).append('\n')
            sink.append("  pinned: ").append(entry.pinned.toString()).append('\n')
            sink
                .append("  lastUsedAt: ")
                .append(entry.lastUsedAt?.toString() ?: "null")
                .append('\n')
        }
    }

    fun decode(text: String): List<Entry> =
        runCatching { decodePreview(text).entries }.getOrDefault(emptyList())

    fun decodeValidated(text: String): List<Entry> {
        val preview = decodePreview(text)
        preview.invalidRows.firstOrNull()?.let { row ->
            throw BackupImportValidationException(row.issue!!.reason, row.issue)
        }
        return validateEntries(preview.entries)
    }

    fun decodePreview(text: String): BackupImportPreview {
        if (text.isBlank()) {
            throw BackupImportValidationException(BackupImportValidationReason.EMPTY_BACKUP)
        }
        val lines = text.lines()
        val itemStarts = lines.mapIndexedNotNull { index, line ->
            index.takeIf { line.trimStart().startsWith("- ") }
        }
        if (itemStarts.isEmpty()) {
            throw BackupImportValidationException(BackupImportValidationReason.MALFORMED_ROW)
        }
        val rows = itemStarts.mapIndexed { itemIndex, startIndex ->
            val endIndex = itemStarts.getOrNull(itemIndex + 1) ?: lines.size
            var user: String? = null
            var pass: String? = null
            var pinned = false
            var lastUsedAt: Long? = null
            var malformed = false
            val seenKeys = mutableSetOf<String>()
            for (lineIndex in startIndex until endIndex) {
                val trimmed = lines[lineIndex].trimStart()
                val fieldLine =
                    if (lineIndex == startIndex) trimmed.removePrefix("- ").trim() else trimmed
                if (fieldLine.isBlank() || fieldLine.startsWith("#")) continue
                val separator = fieldLine.indexOf(':')
                if (separator <= 0) {
                    malformed = true
                    continue
                }
                val key = fieldLine.substring(0, separator).trim()
                val value = fieldLine.substring(separator + 1).trim()
                if (!seenKeys.add(key)) {
                    malformed = true
                }
                when (key) {
                    "user" ->
                        parseScalar(value).also { parsed ->
                            if (parsed == null) malformed = true else user = parsed
                        }
                    "pass" ->
                        parseScalar(value).also { parsed ->
                            if (parsed == null) malformed = true else pass = parsed
                        }
                    "pinned" ->
                        if (value.toBooleanStrictOrNull() == null) malformed = true
                        else pinned = value.toBoolean()
                    "lastUsedAt" ->
                        if (value != "null" && value.toLongOrNull() == null) malformed = true
                        else lastUsedAt = value.toLongOrNull()
                    else -> malformed = true
                }
            }
            val issue =
                when {
                    malformed ->
                        BackupImportIssue(
                            rowNumber = startIndex + 1,
                            reason = BackupImportValidationReason.MALFORMED_ROW,
                        )
                    user.isNullOrBlank() ->
                        BackupImportIssue(
                            rowNumber = startIndex + 1,
                            column = "user",
                            reason = BackupImportValidationReason.BLANK_REQUIRED_FIELD,
                        )
                    pass.isNullOrBlank() ->
                        BackupImportIssue(
                            rowNumber = startIndex + 1,
                            column = "pass",
                            reason = BackupImportValidationReason.BLANK_REQUIRED_FIELD,
                        )
                    else -> null
                }
            BackupImportRow(
                rowNumber = startIndex + 1,
                entry =
                    if (issue == null) {
                        Entry(
                            user = user!!,
                            pass = pass!!,
                            pinned = pinned,
                            lastUsedAt = lastUsedAt,
                        )
                    } else {
                        null
                    },
                issue = issue,
            )
        }
        return BackupImportPreview.fromRows(rows, currentCount = 0)
    }

    fun decode(reader: Reader): Sequence<Entry> = sequence {
        reader.buffered().use { buffered ->
            var user = ""
            var pass = ""
            var pinned = false
            var lastUsedAt: Long? = null
            var inItem = false

            fun reset() {
                user = ""
                pass = ""
                pinned = false
                lastUsedAt = null
                inItem = true
            }

            fun applyField(fieldLine: String) {
                val idx = fieldLine.indexOf(':')
                if (idx <= 0) return
                val key = fieldLine.substring(0, idx).trim()
                val value = fieldLine.substring(idx + 1).trim()
                when (key) {
                    "user" -> user = unquote(value)
                    "pass" -> pass = unquote(value)
                    "pinned" -> pinned = value.toBooleanStrictOrNull() ?: false
                    "lastUsedAt" -> lastUsedAt = value.toLongOrNull()
                }
            }

            fun flush(): Entry? =
                if (inItem) {
                    Entry(user = user, pass = pass, pinned = pinned, lastUsedAt = lastUsedAt)
                } else {
                    null
                }

            var rawLine = buffered.readLine()
            while (rawLine != null) {
                val line = rawLine.trimEnd()
                if (line.isNotBlank() && !line.trimStart().startsWith("#")) {
                    val trimmedStart = line.trimStart()
                    if (trimmedStart.startsWith("- ")) {
                        flush()?.let { yield(it) }
                        reset()
                        applyField(trimmedStart.removePrefix("- ").trim())
                    } else {
                        applyField(trimmedStart)
                    }
                }
                rawLine = buffered.readLine()
            }
            flush()?.let { yield(it) }
        }
    }

    private fun quote(value: String): String {
        val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
        return "\"$escaped\""
    }

    private fun parseScalar(raw: String): String? {
        val value = raw.trim()
        if (value.startsWith("\"")) {
            if (value.length < 2 || !value.endsWith("\"")) return null
            return unquote(value)
        }
        if ('"' in value) return null
        return value
    }

    private fun unquote(raw: String): String {
        val v = raw.trim()
        if (v.startsWith("\"") && v.endsWith("\"") && v.length >= 2) {
            return v.substring(1, v.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
        }
        return v
    }
}
