package com.copynote.app.data

import android.content.Context
import android.net.Uri
import com.copynote.app.model.Entry
import java.io.File

enum class FileFormat {
    YAML,
    CSV,
}

interface EntryPersistence {
    fun load(): List<Entry>

    fun save(entries: List<Entry>)

    /**
     * Compatibility-only direct import path. Interactive imports use [previewImport] and commit the
     * retained selection.
     */
    @Deprecated("Use previewImport followed by save")
    fun importFrom(uri: Uri, format: FileFormat): List<Entry>

    fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview

    fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>)

    fun exportDebugLog(uri: Uri, log: String)
}

internal interface DocumentStore {
    fun read(uri: Uri): String?

    fun write(uri: Uri, text: String)
}

private class ContentResolverDocumentStore(private val context: Context) : DocumentStore {
    override fun read(uri: Uri): String? =
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
            BackupImportLimits.readText(it)
        }

    override fun write(uri: Uri, text: String) {
        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text) }
    }
}

class EntryStore
internal constructor(
    private val localStore: LocalTextStore,
    private val documentStore: DocumentStore,
) : EntryPersistence {

    constructor(
        context: Context
    ) : this(
        localStore = PlainTextFileStore(File(context.filesDir, "entries.yml")),
        documentStore = ContentResolverDocumentStore(context),
    )

    override fun load(): List<Entry> {
        return localStore.readText()?.let(YamlCodec::decode).orEmpty()
    }

    override fun save(entries: List<Entry>) {
        localStore.writeText(YamlCodec.encode(entries))
    }

    @Deprecated("Use previewImport followed by save")
    override fun importFrom(uri: Uri, format: FileFormat): List<Entry> {
        val text =
            documentStore.read(uri)
                ?: throw EntryStorageException(
                    operation = StorageOperation.BACKUP_READ,
                    reason = StorageFailureReason.BACKUP_READ_FAILED,
                )
        return when (format) {
            FileFormat.YAML -> YamlCodec.decodeValidated(text)
            FileFormat.CSV -> CsvCodec.decodeValidated(text)
        }
    }

    override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview {
        val text =
            documentStore.read(uri)
                ?: throw EntryStorageException(
                    operation = StorageOperation.BACKUP_READ,
                    reason = StorageFailureReason.BACKUP_READ_FAILED,
                )
        return when (format) {
            FileFormat.YAML -> YamlCodec.decodePreview(text)
            FileFormat.CSV -> CsvCodec.decodePreview(text)
        }
    }

    override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) {
        val text =
            when (format) {
                FileFormat.YAML -> YamlCodec.encode(entries)
                FileFormat.CSV -> CsvCodec.encode(entries)
            }
        try {
            documentStore.write(uri, text)
        } catch (error: Exception) {
            throw EntryStorageException(
                operation = StorageOperation.BACKUP_WRITE,
                reason = StorageFailureReason.BACKUP_WRITE_FAILED,
                cause = error,
            )
        }
    }

    override fun exportDebugLog(uri: Uri, log: String) {
        try {
            documentStore.write(uri, log)
        } catch (error: Exception) {
            throw EntryStorageException(
                operation = StorageOperation.BACKUP_WRITE,
                reason = StorageFailureReason.BACKUP_WRITE_FAILED,
                cause = error,
            )
        }
    }
}
