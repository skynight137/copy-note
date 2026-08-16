package com.copynote.app.data

import android.net.Uri
import com.copynote.app.model.Entry

data class AccountPage(
    val entries: List<Entry>,
    val totalMatches: Int,
    val offset: Int,
    val hasNext: Boolean,
)

data class AccountWindow(
    val entries: List<Entry>,
    val targetIndex: Int,
)

interface AccountRepository {
    fun page(query: String, offset: Int, limit: Int): AccountPage

    fun pinned(limit: Int): List<Entry>

    fun openWindow(id: String, radius: Int): AccountWindow

    fun save(entry: Entry)

    fun delete(id: String)

    fun setPinned(id: String, pinned: Boolean)

    fun markUsed(id: String, timestamp: Long)

    fun replaceAll(entries: Sequence<Entry>): Int

    fun appendAll(entries: Sequence<Entry>): Int

    /**
     * Compatibility-only direct import path. Interactive imports use [previewImport] and commit the
     * retained selection.
     */
    @Deprecated("Use previewImport followed by replaceAll or appendAll")
    fun importFrom(uri: Uri, format: FileFormat): Sequence<Entry>

    fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview

    fun export(format: FileFormat, sink: Appendable)

    fun exportTo(uri: Uri, format: FileFormat)

    fun exportDebugLog(uri: Uri, log: String)
}
