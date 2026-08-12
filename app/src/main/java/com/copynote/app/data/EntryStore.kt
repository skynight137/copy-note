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

    fun importFrom(uri: Uri, format: FileFormat): List<Entry>

    fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>)

    fun exportDebugLog(uri: Uri, log: String)
}

internal interface DocumentStore {
    fun read(uri: Uri): String?

    fun write(uri: Uri, text: String)
}

private class ContentResolverDocumentStore(private val context: Context) : DocumentStore {
    override fun read(uri: Uri): String? =
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }

    override fun write(uri: Uri, text: String) {
        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text) }
    }
}

/**
 * Handles both:
 * - internal persistence (entries.yml in app-private storage, so the list survives between app
 *   launches without re-importing every time)
 * - explicit load/export to a user-chosen file via Storage Access Framework
 */
class EntryStore
internal constructor(
    context: Context,
    private val storeFile: File,
    private val encryptedStoreProvider: () -> EncryptedTextStore,
    private val documentStore: DocumentStore,
) : EntryPersistence {

    constructor(
        context: Context
    ) : this(
        context = context,
        storeFile = File(context.filesDir, "entries.yml"),
        encryptedStoreProvider = { EncryptedFileStore(context) },
        documentStore = ContentResolverDocumentStore(context),
    )

    override fun load(): List<Entry> {
        val encryptedStore = encryptedStoreProvider()
        encryptedStore.readText()?.let { encrypted ->
            removeLegacyFileIfPresent()
            return YamlCodec.decode(encrypted)
        }
        if (!storeFile.exists()) return emptyList()

        val plaintext = storeFile.readText()
        encryptedStore.migratePlaintext(storeFile)
        return YamlCodec.decode(plaintext)
    }

    override fun save(entries: List<Entry>) {
        encryptedStoreProvider().writeText(YamlCodec.encode(entries))
    }

    override fun importFrom(uri: Uri, format: FileFormat): List<Entry> {
        val text =
            documentStore.read(uri)
                ?: throw EntryStorageException(
                    operation = StorageOperation.BACKUP_READ,
                    reason = StorageFailureReason.BACKUP_READ_FAILED,
                )
        return when (format) {
            FileFormat.YAML -> YamlCodec.decode(text)
            FileFormat.CSV -> CsvCodec.decode(text)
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

    private fun removeLegacyFileIfPresent() {
        if (storeFile.exists() && !storeFile.delete()) {
            throw EntryStorageException(
                operation = StorageOperation.LOAD,
                reason = StorageFailureReason.LEGACY_DELETE_FAILED,
            )
        }
    }
}
