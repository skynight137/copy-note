package com.copynote.app.data

import android.net.Uri
import com.copynote.app.model.Entry
import java.util.Locale

internal class LegacyAccountRepository(
    private val store: EntryPersistence,
    initialEntries: List<Entry>? = null,
) : AccountRepository {

    private var entries: MutableList<Entry>? = initialEntries?.toMutableList()

    private fun currentEntries(): MutableList<Entry> {
        if (entries == null) {
            entries = store.load().toMutableList()
        }
        return entries!!
    }

    override fun page(query: String, offset: Int, limit: Int): AccountPage {
        val normalized = query.trim().lowercase(Locale.ROOT)
        val matching =
            currentEntries()
                .asSequence()
                .filter {
                    normalized.isEmpty() || it.user.lowercase(Locale.ROOT).startsWith(normalized)
                }
                .sortedWith(compareBy<Entry> { it.user.lowercase(Locale.ROOT) }.thenBy { it.id })
                .toList()
        val rows = matching.drop(offset).take(limit)
        return AccountPage(
            entries = rows,
            totalMatches = matching.size,
            offset = offset,
            hasNext = offset + rows.size < matching.size,
        )
    }

    override fun pinned(limit: Int): List<Entry> =
        currentEntries()
            .asSequence()
            .filter { it.pinned }
            .sortedWith(compareBy<Entry> { it.user.lowercase(Locale.ROOT) }.thenBy { it.id })
            .take(limit)
            .toList()

    override fun openWindow(id: String, radius: Int): AccountWindow {
        val ordered = page("", 0, currentEntries().size.coerceAtLeast(1)).entries
        val position = ordered.indexOfFirst { it.id == id }
        if (position < 0) return AccountWindow(emptyList(), -1)
        val start = (position - radius).coerceAtLeast(0)
        return AccountWindow(
            entries = ordered.drop(start).take(radius * 2 + 1),
            targetIndex = position - start,
        )
    }

    override fun save(entry: Entry) {
        val current = currentEntries()
        val index = current.indexOfFirst { it.id == entry.id }
        if (index >= 0) current[index] = entry else current += entry
        store.save(current)
    }

    override fun delete(id: String) {
        val current = currentEntries()
        if (current.removeAll { it.id == id }) store.save(current)
    }

    override fun setPinned(id: String, pinned: Boolean) {
        val current = currentEntries()
        val index = current.indexOfFirst { it.id == id }
        if (index >= 0) {
            current[index] = current[index].copy(pinned = pinned)
            store.save(current)
        }
    }

    override fun markUsed(id: String, timestamp: Long) {
        val current = currentEntries()
        val index = current.indexOfFirst { it.id == id }
        if (index >= 0) {
            current[index] = current[index].copy(lastUsedAt = timestamp)
            store.save(current)
        }
    }

    override fun replaceAll(entries: Sequence<Entry>): Int {
        val replacement = entries.toList()
        this.entries = replacement.toMutableList()
        store.save(replacement)
        return replacement.size
    }

    override fun appendAll(entries: Sequence<Entry>): Int {
        val imported = entries.toList()
        if (imported.isEmpty()) return 0
        currentEntries().addAll(imported)
        store.save(currentEntries())
        return imported.size
    }

    override fun importFrom(uri: Uri, format: FileFormat): Sequence<Entry> =
        store.importFrom(uri, format).asSequence()

    override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview =
        BackupImportPreview.fromEntries(
            entries = store.importFrom(uri, format),
            currentCount = currentEntries().size,
        )

    override fun export(format: FileFormat, sink: Appendable) {
        when (format) {
            FileFormat.YAML -> YamlCodec.encode(currentEntries().asSequence(), sink)
            FileFormat.CSV -> CsvCodec.encode(currentEntries().asSequence(), sink)
        }
    }

    override fun exportTo(uri: Uri, format: FileFormat) {
        store.exportTo(uri, format, currentEntries())
    }

    override fun exportDebugLog(uri: Uri, log: String) {
        store.exportDebugLog(uri, log)
    }
}
