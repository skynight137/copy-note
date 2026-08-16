package com.copynote.app.data

import android.net.Uri
import com.copynote.app.model.Entry

internal class LegacyAccountRepository(
    private val store: EntryPersistence,
    initialEntries: List<Entry>? = null,
) : AccountRepository {

    private var entries: MutableList<Entry>? = initialEntries?.toMutableList()

    private fun currentEntries(): MutableList<Entry> {
        if (entries == null) {
            entries = store.load().toMutableList()
        }
        return entries!!.also(::ensureWithinGrowthBoundary)
    }

    override fun page(query: String, offset: Int, limit: Int): AccountPage {
        return AccountOrdering.page(currentEntries(), query, offset, limit)
    }

    override fun pinned(limit: Int): List<Entry> =
        AccountOrdering.pinned(currentEntries(), limit)

    override fun openWindow(id: String, radius: Int): AccountWindow {
        require(radius >= 0) { "radius must be non-negative" }
        val current = currentEntries()
        val ordered =
            AccountOrdering.page(
                    entries = current,
                    query = "",
                    offset = 0,
                    limit = current.size.coerceAtLeast(1),
                )
                .entries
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
        val updated = current.toMutableList()
        val index = updated.indexOfFirst { it.id == entry.id }
        if (index >= 0) {
            updated[index] = entry
        } else {
            ensureCanGrow(updated.size, 1)
            updated += entry
        }
        store.save(updated)
        entries = updated
    }

    override fun delete(id: String) {
        val current = currentEntries()
        val updated = current.toMutableList()
        if (updated.removeAll { it.id == id }) {
            store.save(updated)
            entries = updated
        }
    }

    override fun setPinned(id: String, pinned: Boolean) {
        val current = currentEntries()
        val updated = current.toMutableList()
        val index = updated.indexOfFirst { it.id == id }
        if (index >= 0) {
            updated[index] = updated[index].copy(pinned = pinned)
            store.save(updated)
            entries = updated
        }
    }

    override fun markUsed(id: String, timestamp: Long) {
        val current = currentEntries()
        val updated = current.toMutableList()
        val index = updated.indexOfFirst { it.id == id }
        if (index >= 0) {
            updated[index] = updated[index].copy(lastUsedAt = timestamp)
            store.save(updated)
            entries = updated
        }
    }

    override fun replaceAll(entries: Sequence<Entry>): Int {
        val replacement = entries.toList()
        ensureWithinGrowthBoundary(replacement)
        store.save(replacement)
        this.entries = replacement.toMutableList()
        return replacement.size
    }

    override fun appendAll(entries: Sequence<Entry>): Int {
        val imported = entries.toList()
        if (imported.isEmpty()) return 0
        val current = currentEntries()
        ensureCanGrow(current.size, imported.size)
        val updated = current.toMutableList().apply { addAll(imported) }
        store.save(updated)
        this.entries = updated
        return imported.size
    }

    @Deprecated("Use previewImport followed by replaceAll or appendAll")
    override fun importFrom(uri: Uri, format: FileFormat): Sequence<Entry> =
        @Suppress("DEPRECATION") store.importFrom(uri, format).asSequence()

    override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview =
        store.previewImport(uri, format).withCurrentCount(currentEntries().size)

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

    private fun ensureCanGrow(currentSize: Int, additionalSize: Int) {
        if (additionalSize > LEGACY_REPOSITORY_MAX_ENTRIES - currentSize) {
            throw legacyGrowthBoundaryFailure()
        }
    }

    private fun ensureWithinGrowthBoundary(values: List<Entry>) {
        if (values.size > LEGACY_REPOSITORY_MAX_ENTRIES) {
            throw legacyGrowthBoundaryFailure()
        }
    }

    private fun legacyGrowthBoundaryFailure(): EntryStorageException =
        EntryStorageException(
            operation = StorageOperation.LOAD,
            reason = StorageFailureReason.LOCAL_READ_FAILED,
        )

    private companion object {
        const val LEGACY_REPOSITORY_MAX_ENTRIES = 10_000
    }
}
