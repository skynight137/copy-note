package com.copynote.app.data

import android.content.Context
import android.net.Uri
import com.copynote.app.model.Entry
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.text.Appendable
import net.zetetic.database.sqlcipher.SQLiteDatabase

private fun initializeSqlCipher(context: Context): Context {
    System.loadLibrary("sqlcipher")
    return context
}

class SQLiteAccountRepository
private constructor(
    private val database: AccountDatabase,
    private val legacyFile: File,
    private val importReader: (Uri) -> java.io.Reader,
    private val exportWriter: (Uri) -> java.io.Writer,
) : AccountRepository {
    private val matchCountCache = mutableMapOf<String, Int>()

    constructor(
        context: Context
    ) : this(
        database =
            AccountDatabase.open(
                initializeSqlCipher(context),
                File(context.filesDir, LEGACY_FILE_NAME),
                DatabaseKeyStore(context),
            ),
        legacyFile = File(context.filesDir, LEGACY_FILE_NAME),
        importReader = { uri ->
            context.contentResolver.openInputStream(uri)?.let {
                InputStreamReader(it, StandardCharsets.UTF_8)
            }
                ?: throw EntryStorageException(
                    operation = StorageOperation.BACKUP_READ,
                    reason = StorageFailureReason.BACKUP_READ_FAILED,
                )
        },
        exportWriter = { uri ->
            context.contentResolver.openOutputStream(uri)?.let {
                OutputStreamWriter(it, StandardCharsets.UTF_8)
            }
                ?: throw EntryStorageException(
                    operation = StorageOperation.BACKUP_WRITE,
                    reason = StorageFailureReason.BACKUP_WRITE_FAILED,
                )
        },
    )

    override fun page(query: String, offset: Int, limit: Int): AccountPage {
        require(offset >= 0) { "offset must be non-negative" }
        require(limit > 0) { "limit must be positive" }
        return withStorage(StorageOperation.LOAD, StorageFailureReason.LOCAL_READ_FAILED) {
            val database = database.openWritableDatabase()
            database.ensureReady()
            val entriesWithLookahead =
                this.database.queryPage(database, query, offset, limit + 1)
            val entries = entriesWithLookahead.take(limit)
            val total = cachedMatchCount(database, query)
            AccountPage(
                entries = entries,
                totalMatches = total,
                offset = offset,
                hasNext = entriesWithLookahead.size > limit,
            )
        }
    }

    override fun pinned(limit: Int): List<Entry> =
        withStorage(StorageOperation.LOAD, StorageFailureReason.LOCAL_READ_FAILED) {
            val database = database.openWritableDatabase()
            database.ensureReady()
            this.database.queryPinned(database, limit)
        }

    override fun openWindow(id: String, radius: Int): AccountWindow =
        withStorage(StorageOperation.LOAD, StorageFailureReason.LOCAL_READ_FAILED) {
            require(radius >= 0) { "radius must be non-negative" }
            val database = database.openWritableDatabase()
            database.ensureReady()
            val target =
                this.database.find(database, id)
                    ?: return@withStorage AccountWindow(emptyList(), -1)
            val position = this.database.countBefore(database, target)
            val start = (position - radius).coerceAtLeast(0)
            AccountWindow(
                entries = this.database.queryWindow(database, start, radius * 2 + 1),
                targetIndex = position - start,
            )
        }

    override fun save(entry: Entry) {
        withStorage(StorageOperation.SAVE, StorageFailureReason.LOCAL_WRITE_FAILED) {
            val database = database.openWritableDatabase()
            database.ensureReady()
            database.beginTransaction()
            try {
                database.delete("entries", "id = ?", arrayOf(entry.id))
                this.database.insert(database, entry)
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
            invalidateMatchCountCache()
        }
    }

    override fun delete(id: String) {
        withStorage(StorageOperation.SAVE, StorageFailureReason.LOCAL_WRITE_FAILED) {
            val database = database.openWritableDatabase()
            database.ensureReady()
            database.delete("entries", "id = ?", arrayOf(id))
            invalidateMatchCountCache()
        }
    }

    override fun setPinned(id: String, pinned: Boolean) {
        updateRow(id, "pinned", if (pinned) 1 else 0)
    }

    override fun markUsed(id: String, timestamp: Long) {
        updateRow(id, "last_used_at", timestamp)
    }

    override fun replaceAll(entries: Sequence<Entry>): Int =
        withStorage(StorageOperation.SAVE, StorageFailureReason.LOCAL_WRITE_FAILED) {
            val database = database.openWritableDatabase()
            database.ensureReady()
            var count = 0
            database.beginTransaction()
            try {
                this.database.clear(database)
                entries.forEach {
                    this.database.insert(database, it)
                    count += 1
                }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
            invalidateMatchCountCache()
            count
        }

    override fun appendAll(entries: Sequence<Entry>): Int =
        withStorage(StorageOperation.SAVE, StorageFailureReason.LOCAL_WRITE_FAILED) {
            val database = database.openWritableDatabase()
            database.ensureReady()
            var count = 0
            database.beginTransaction()
            try {
                entries.forEach {
                    this.database.insert(database, it)
                    count += 1
                }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
            invalidateMatchCountCache()
            count
        }

    @Deprecated("Use previewImport followed by replaceAll or appendAll")
    override fun importFrom(uri: Uri, format: FileFormat): Sequence<Entry> {
        val reader =
            try {
                importReader(uri)
            } catch (error: EntryStorageException) {
                throw error
            } catch (error: Exception) {
                throw EntryStorageException(
                    operation = StorageOperation.BACKUP_READ,
                    reason = StorageFailureReason.BACKUP_READ_FAILED,
                    cause = error,
                )
            }
        return try {
            val text = reader.use { BackupImportLimits.readText(it) }
            when (format) {
                FileFormat.YAML -> YamlCodec.decodeValidated(text).asSequence()
                FileFormat.CSV -> CsvCodec.decodeValidated(text).asSequence()
            }
        } catch (error: BackupImportValidationException) {
            throw error
        } catch (error: Exception) {
            throw EntryStorageException(
                operation = StorageOperation.BACKUP_READ,
                reason = StorageFailureReason.BACKUP_READ_FAILED,
                cause = error,
            )
        }
    }

    override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview {
        val preview =
            try {
                val reader = importReader(uri)
                val text = reader.use { BackupImportLimits.readText(it) }
                when (format) {
                    FileFormat.YAML -> YamlCodec.decodePreview(text)
                    FileFormat.CSV -> CsvCodec.decodePreview(text)
                }
            } catch (error: BackupImportValidationException) {
                throw error
            } catch (error: Exception) {
                throw EntryStorageException(
                    operation = StorageOperation.BACKUP_READ,
                    reason = StorageFailureReason.BACKUP_READ_FAILED,
                    cause = error,
                )
            }
        val currentCount =
            withStorage(StorageOperation.LOAD, StorageFailureReason.LOCAL_READ_FAILED) {
                val database = database.openWritableDatabase()
                database.ensureReady()
                this.database.count(database)
            }
        return preview.withCurrentCount(currentCount)
    }

    override fun export(format: FileFormat, sink: Appendable) {
        withStorage(StorageOperation.BACKUP_WRITE, StorageFailureReason.BACKUP_WRITE_FAILED) {
            val database = database.openWritableDatabase()
            database.ensureReady()
            val rows = this@SQLiteAccountRepository.database.orderedEntries(database)
            when (format) {
                FileFormat.YAML -> YamlCodec.encode(rows, sink)
                FileFormat.CSV -> CsvCodec.encode(rows, sink)
            }
        }
    }

    override fun exportTo(uri: Uri, format: FileFormat) {
        val writer =
            try {
                exportWriter(uri)
            } catch (error: EntryStorageException) {
                throw error
            } catch (error: Exception) {
                throw EntryStorageException(
                    operation = StorageOperation.BACKUP_WRITE,
                    reason = StorageFailureReason.BACKUP_WRITE_FAILED,
                    cause = error,
                )
            }
        try {
            export(format, writer)
            writer.flush()
        } catch (error: EntryStorageException) {
            throw error
        } catch (error: Exception) {
            throw EntryStorageException(
                operation = StorageOperation.BACKUP_WRITE,
                reason = StorageFailureReason.BACKUP_WRITE_FAILED,
                cause = error,
            )
        } finally {
            writer.close()
        }
    }

    override fun exportDebugLog(uri: Uri, log: String) {
        val writer =
            try {
                exportWriter(uri)
            } catch (error: EntryStorageException) {
                throw error
            } catch (error: Exception) {
                throw EntryStorageException(
                    operation = StorageOperation.BACKUP_WRITE,
                    reason = StorageFailureReason.BACKUP_WRITE_FAILED,
                    cause = error,
                )
            }
        try {
            writer.use {
                it.write(log)
                it.flush()
            }
        } catch (error: EntryStorageException) {
            throw error
        } catch (error: Exception) {
            throw EntryStorageException(
                operation = StorageOperation.BACKUP_WRITE,
                reason = StorageFailureReason.BACKUP_WRITE_FAILED,
                cause = error,
            )
        }
    }

    private fun updateRow(id: String, column: String, value: Any) {
        withStorage(StorageOperation.SAVE, StorageFailureReason.LOCAL_WRITE_FAILED) {
            val database = database.openWritableDatabase()
            database.ensureReady()
            database.execSQL("UPDATE entries SET $column = ? WHERE id = ?", arrayOf(value, id))
        }
    }

    private fun cachedMatchCount(database: SQLiteDatabase, query: String): Int {
        val key = query.trim().lowercase(Locale.ROOT)
        return synchronized(matchCountCache) {
            matchCountCache.getOrPut(key) { this.database.countMatches(database, query) }
        }
    }

    private fun invalidateMatchCountCache() {
        synchronized(matchCountCache) { matchCountCache.clear() }
    }

    private fun <T> withStorage(
        operation: StorageOperation,
        reason: StorageFailureReason,
        block: () -> T,
    ): T {
        return try {
            block()
        } catch (error: EntryStorageException) {
            throw error
        } catch (error: Exception) {
            throw EntryStorageException(operation = operation, reason = reason, cause = error)
        }
    }

    private fun SQLiteDatabase.ensureReady() {
        database.ensureMigrated {
            try {
                if (!legacyFile.exists()) {
                    emptyList()
                } else {
                    YamlCodec.decodeValidated(legacyFile.bufferedReader(StandardCharsets.UTF_8))
                }
            } catch (error: EntryStorageException) {
                throw error
            } catch (error: Exception) {
                throw EntryStorageException(
                    operation = StorageOperation.LOAD,
                    reason = StorageFailureReason.LOCAL_READ_FAILED,
                    cause = error,
                )
            }
        }
    }

    companion object {
        private const val LEGACY_FILE_NAME = "entries.yml"
    }
}
