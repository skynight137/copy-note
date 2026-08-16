package com.copynote.app.data

import com.copynote.app.model.Entry
import java.util.Locale

internal object AccountOrdering {
    private val comparator = compareBy<Entry> { it.user.lowercase(Locale.ROOT) }.thenBy { it.id }

    fun page(entries: Iterable<Entry>, query: String, offset: Int, limit: Int): AccountPage {
        require(offset >= 0) { "offset must be non-negative" }
        require(limit > 0) { "limit must be positive" }
        val normalized = query.trim().lowercase(Locale.ROOT)
        val matching =
            entries
                .asSequence()
                .filter {
                    normalized.isEmpty() || it.user.lowercase(Locale.ROOT).startsWith(normalized)
                }
                .sortedWith(comparator)
                .toList()
        val rows = matching.drop(offset).take(limit)
        return AccountPage(
            entries = rows,
            totalMatches = matching.size,
            offset = offset,
            hasNext = offset + rows.size < matching.size,
        )
    }

    fun pinned(entries: Iterable<Entry>, limit: Int): List<Entry> {
        require(limit > 0) { "limit must be positive" }
        return entries.asSequence().filter { it.pinned }.sortedWith(comparator).take(limit).toList()
    }
}
