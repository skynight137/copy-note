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

    fun decode(text: String): List<Entry> = decode(text.reader()).toList()

    fun decodeValidated(text: String): List<Entry> {
        if (text.isBlank()) {
            throw BackupImportValidationException(BackupImportValidationReason.EMPTY_BACKUP)
        }
        val itemCount =
            text.lineSequence().count { line ->
                val trimmed = line.trimStart()
                trimmed.startsWith("- ")
            }
        if (itemCount == 0) {
            throw BackupImportValidationException(BackupImportValidationReason.MALFORMED_ROW)
        }
        val entries = decode(text).toList()
        if (entries.size != itemCount) {
            throw BackupImportValidationException(BackupImportValidationReason.MALFORMED_ROW)
        }
        return validateEntries(entries)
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

    private fun unquote(raw: String): String {
        val v = raw.trim()
        if (v.startsWith("\"") && v.endsWith("\"") && v.length >= 2) {
            return v.substring(1, v.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
        }
        return v
    }
}
