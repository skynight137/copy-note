package com.copynote.app.data

import com.copynote.app.model.Entry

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
        if (entries.isEmpty()) return ""
        val sb = StringBuilder()
        for (e in entries) {
            sb.append("- user: ").append(quote(e.user)).append('\n')
            sb.append("  pass: ").append(quote(e.pass)).append('\n')
            sb.append("  pinned: ").append(e.pinned).append('\n')
            sb.append("  lastUsedAt: ").append(e.lastUsedAt?.toString() ?: "null").append('\n')
        }
        return sb.toString()
    }

    fun decode(text: String): List<Entry> {
        val entries = mutableListOf<Entry>()
        var user = ""
        var pass = ""
        var pinned = false
        var lastUsedAt: Long? = null
        var inItem = false

        fun flush() {
            if (inItem) {
                entries.add(
                    Entry(user = user, pass = pass, pinned = pinned, lastUsedAt = lastUsedAt)
                )
            }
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

        for (rawLine in text.lines()) {
            val line = rawLine.trimEnd()
            if (line.isBlank() || line.trimStart().startsWith("#")) continue

            val trimmedStart = line.trimStart()
            if (trimmedStart.startsWith("- ")) {
                flush()
                inItem = true
                user = ""
                pass = ""
                pinned = false
                lastUsedAt = null
                applyField(trimmedStart.removePrefix("- ").trim())
            } else {
                applyField(trimmedStart)
            }
        }
        flush()
        return entries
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
