package com.copynote.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase as PlainSQLiteDatabase
import android.database.sqlite.SQLiteException
import com.copynote.app.model.Entry
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper

internal class AccountDatabase
private constructor(
    context: Context,
    private val legacyFile: File,
    passphrase: ByteArray,
    databaseName: String,
) :
    SQLiteOpenHelper(
        context,
        databaseName,
        Base64.getEncoder().encodeToString(passphrase),
        null,
        DATABASE_VERSION,
        1,
        null,
        null,
        false,
    ) {
    private val migrationLock =
        MigrationLock(File(context.getDatabasePath(databaseName).path + MIGRATION_LOCK_SUFFIX))

    override fun onCreate(database: SQLiteDatabase) {
        database.execSQL(
            """
            CREATE TABLE entries (
                id TEXT PRIMARY KEY NOT NULL,
                user TEXT NOT NULL,
                user_normalized TEXT NOT NULL,
                pass TEXT NOT NULL,
                pinned INTEGER NOT NULL DEFAULT 0,
                last_used_at INTEGER NULL
            )
            """
                .trimIndent()
        )
        database.execSQL("CREATE INDEX entries_user_normalized ON entries(user_normalized)")
        database.execSQL("CREATE INDEX entries_order ON entries(user_normalized, id)")
        database.execSQL(
            "CREATE TABLE metadata (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)"
        )
    }

    override fun onUpgrade(database: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS metadata (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)"
            )
        }
        if (oldVersion < 3) {
            database.execSQL("DROP INDEX IF EXISTS entries_order")
            database.execSQL("CREATE INDEX entries_order ON entries(user_normalized, id)")
        }
    }

    fun openWritableDatabase(): SQLiteDatabase = writableDatabase

    @Synchronized
    fun ensureMigrated(readLegacy: () -> Sequence<Entry>) {
        migrationLock.withLock {
            val database = openWritableDatabase()
            if (isMigrationComplete(database)) return@withLock

            database.beginTransaction()
            try {
                if (count(database) == 0 && legacyFile.exists()) {
                    readLegacy().forEach { insert(database, it) }
                }
                setMigrationComplete(database)
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
        }
    }

    fun count(database: SQLiteDatabase = openWritableDatabase()): Int =
        database.rawQuery("SELECT COUNT(*) FROM entries", null).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    fun queryPage(database: SQLiteDatabase, query: String, offset: Int, limit: Int): List<Entry> {
        val prefix = prefixSelection(query)
        return queryEntries(database, prefix?.first, prefix?.second, offset, limit)
    }

    fun countMatches(database: SQLiteDatabase, query: String): Int {
        val prefix = prefixSelection(query)
        return database
            .query(
                "entries",
                arrayOf("COUNT(*)"),
                prefix?.first,
                prefix?.second,
                null,
                null,
                null,
            )
            .use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }
    }

    fun queryPinned(database: SQLiteDatabase, limit: Int): List<Entry> =
        database
            .query(
                "entries",
                ENTRY_COLUMNS,
                "pinned = ?",
                arrayOf("1"),
                null,
                null,
                ORDER_BY,
                limit.toString(),
            )
            .use { cursor -> cursor.toEntries() }

    fun find(database: SQLiteDatabase, id: String): Entry? =
        database
            .query(
                "entries",
                ENTRY_COLUMNS,
                "id = ?",
                arrayOf(id),
                null,
                null,
                null,
                "1",
            )
            .use { cursor ->
                if (cursor.moveToFirst()) cursor.toEntry() else null
            }

    fun countBefore(database: SQLiteDatabase, entry: Entry): Int {
        val normalized = entry.user.lowercase(java.util.Locale.ROOT)
        return database
            .query(
                "entries",
                arrayOf("COUNT(*)"),
                "user_normalized < ? OR (user_normalized = ? AND id < ?)",
                arrayOf(normalized, normalized, entry.id),
                null,
                null,
                null,
            )
            .use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }
    }

    fun queryWindow(database: SQLiteDatabase, offset: Int, limit: Int): List<Entry> =
        queryEntries(database, selection = null, selectionArgs = null, offset, limit)

    fun insert(database: SQLiteDatabase, entry: Entry) {
        database.insertOrThrow("entries", null, entry.toContentValues())
    }

    fun update(database: SQLiteDatabase, entry: Entry) {
        database.update(
            "entries",
            entry.toContentValues(),
            "id = ?",
            arrayOf(entry.id),
        )
    }

    fun clear(database: SQLiteDatabase) {
        database.delete("entries", null, null)
    }

    fun orderedEntries(database: SQLiteDatabase): Sequence<Entry> = sequence {
        database
            .query(
                "entries",
                ENTRY_COLUMNS,
                null,
                null,
                null,
                null,
                ORDER_BY,
            )
            .use { cursor ->
                while (cursor.moveToNext()) {
                    yield(cursor.toEntry())
                }
            }
    }

    private fun isMigrationComplete(database: SQLiteDatabase): Boolean =
        database
            .query(
                "metadata",
                arrayOf("value"),
                "key = ?",
                arrayOf(MIGRATION_KEY),
                null,
                null,
                null,
                "1",
            )
            .use { cursor -> cursor.moveToFirst() }

    private fun setMigrationComplete(database: SQLiteDatabase) {
        database.insertWithOnConflict(
            "metadata",
            null,
            ContentValues().apply {
                put("key", MIGRATION_KEY)
                put("value", "true")
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private fun prefixSelection(query: String): Pair<String, Array<String>>? {
        val prefix = query.trim().lowercase(java.util.Locale.ROOT)
        if (prefix.isEmpty()) return null

        val upperBound = nextLexicographicPrefix(prefix)
        return if (upperBound == null) {
            "user_normalized >= ?" to arrayOf(prefix)
        } else {
            "user_normalized >= ? AND user_normalized < ?" to arrayOf(prefix, upperBound)
        }
    }

    private fun queryEntries(
        database: SQLiteDatabase,
        selection: String?,
        selectionArgs: Array<String>?,
        offset: Int,
        limit: Int,
    ): List<Entry> {
        val whereClause = selection?.let { " WHERE $it" }.orEmpty()
        val arguments =
            (selectionArgs?.toList().orEmpty() + limit.toString() + offset.toString())
                .toTypedArray()
        return database
            .rawQuery(
                """
                SELECT ${ENTRY_COLUMNS.joinToString(", ")}
                FROM entries$whereClause
                ORDER BY $ORDER_BY
                LIMIT ? OFFSET ?
                """
                    .trimIndent(),
                arguments,
            )
            .use { cursor -> cursor.toEntries() }
    }

    private fun nextLexicographicPrefix(value: String): String? {
        val codePoints = value.codePoints().toArray()
        for (index in codePoints.lastIndex downTo 0) {
            if (codePoints[index] < Character.MAX_CODE_POINT) {
                return buildString {
                    for (prefixIndex in 0 until index) {
                        appendCodePoint(codePoints[prefixIndex])
                    }
                    appendCodePoint(codePoints[index] + 1)
                }
            }
        }
        return null
    }

    private fun android.database.Cursor.toEntries(): List<Entry> = buildList {
        while (moveToNext()) add(toEntry())
    }

    private fun android.database.Cursor.toEntry(): Entry =
        Entry(
            id = getString(getColumnIndexOrThrow("id")),
            user = getString(getColumnIndexOrThrow("user")),
            pass = getString(getColumnIndexOrThrow("pass")),
            pinned = getInt(getColumnIndexOrThrow("pinned")) != 0,
            lastUsedAt =
                getColumnIndexOrThrow("last_used_at").let { index ->
                    if (isNull(index)) null else getLong(index)
                },
        )

    private fun Entry.toContentValues(): ContentValues =
        ContentValues().apply {
            put("id", id)
            put("user", user)
            put("user_normalized", user.lowercase(java.util.Locale.ROOT))
            put("pass", pass)
            put("pinned", if (pinned) 1 else 0)
            if (lastUsedAt == null) putNull("last_used_at") else put("last_used_at", lastUsedAt)
        }

    companion object {
        private const val DATABASE_NAME = "accounts.db"
        private const val DATABASE_VERSION = 3
        private const val MIGRATION_KEY = "legacy_yaml_migrated"
        private const val RECOVERY_SUFFIX = ".plaintext-recovery"
        private const val TEMP_SUFFIX = ".encrypted.tmp"
        private const val MIGRATION_LOCK_SUFFIX = ".migration.lock"
        private const val ORDER_BY = "user_normalized ASC, id ASC"
        private val ENTRY_COLUMNS =
            arrayOf("id", "user", "user_normalized", "pass", "pinned", "last_used_at")

        fun open(
            context: Context,
            legacyFile: File,
            keyStore: DatabaseKeyStore,
        ): AccountDatabase {
            val databaseFile = context.getDatabasePath(DATABASE_NAME)
            val recoveryFile = File(databaseFile.path + RECOVERY_SUFFIX)
            return MigrationLock(File(databaseFile.path + MIGRATION_LOCK_SUFFIX)).withLock {
                if (!databaseFile.exists() && recoveryFile.exists()) {
                    move(recoveryFile, databaseFile)
                }

                val passphrase =
                    if (!databaseFile.exists()) {
                        keyStore.getOrCreateDatabasePassphrase()
                    } else if (keyStore.hasStoredDatabasePassphrase()) {
                        keyStore.getOrCreateDatabasePassphrase()
                    } else {
                        if (!isPlaintextDatabase(databaseFile)) {
                            throw DatabaseKeyException(
                                "Encrypted account database key is unavailable."
                            )
                        }
                        val generated = keyStore.createDatabasePassphrase()
                        try {
                            migratePlaintextDatabase(context, databaseFile, legacyFile, generated)
                            keyStore.storeDatabasePassphrase(generated)
                            recoveryFile.delete()
                        } catch (error: Exception) {
                            if (databaseFile.exists() && recoveryFile.exists()) {
                                databaseFile.delete()
                                move(recoveryFile, databaseFile)
                            }
                            throw error
                        } finally {
                            generated.fill(0)
                        }
                        keyStore.getOrCreateDatabasePassphrase()
                    }

                AccountDatabase(context, legacyFile, passphrase, DATABASE_NAME).also {
                    if (recoveryFile.exists()) {
                        it.openWritableDatabase().close()
                        recoveryFile.delete()
                    }
                }
            }
        }

        private fun isPlaintextDatabase(file: File): Boolean {
            if (!file.isFile) return false
            return try {
                PlainSQLiteDatabase.openDatabase(
                        file.path,
                        null,
                        PlainSQLiteDatabase.OPEN_READONLY,
                    )
                    .use { database ->
                        database
                            .rawQuery(
                                "SELECT id, user, user_normalized, pass, pinned, last_used_at FROM entries LIMIT 1",
                                null,
                            )
                            .use {}
                    }
                true
            } catch (_: SQLiteException) {
                false
            } catch (_: Exception) {
                false
            }
        }

        private fun migratePlaintextDatabase(
            context: Context,
            source: File,
            legacyFile: File,
            passphrase: ByteArray,
        ) {
            val temporary = File(source.path + TEMP_SUFFIX)
            val recovery = File(source.path + RECOVERY_SUFFIX)
            temporary.delete()
            val plain =
                PlainSQLiteDatabase.openDatabase(
                    source.path,
                    null,
                    PlainSQLiteDatabase.OPEN_READONLY,
                )
            try {
                val sourceCount =
                    copyPlaintextDatabase(
                        context = context,
                        legacyFile = legacyFile,
                        passphrase = passphrase,
                        temporary = temporary,
                        plain = plain,
                    )
                plain.close()

                move(source, recovery)
                try {
                    move(temporary, source)
                    verifyMigratedDatabase(
                        context = context,
                        legacyFile = legacyFile,
                        passphrase = passphrase,
                        source = source,
                        sourceCount = sourceCount,
                    )
                } catch (error: Exception) {
                    rollbackMigration(source, recovery)
                    throw error
                }
            } catch (error: Exception) {
                cleanupTemporaryMigrationFile(temporary)
                plain.close()
                throw error
            }
        }

        private fun copyPlaintextDatabase(
            context: Context,
            legacyFile: File,
            passphrase: ByteArray,
            temporary: File,
            plain: PlainSQLiteDatabase,
        ): Int {
            val encrypted =
                AccountDatabase(
                    context,
                    legacyFile,
                    passphrase,
                    temporary.name,
                )
            return try {
                val encryptedDatabase = encrypted.openWritableDatabase()
                encryptedDatabase.beginTransaction()
                try {
                    copyEntries(plain, encryptedDatabase)
                    copyMetadata(plain, encryptedDatabase)
                    val sourceCount = countRows(plain, "entries")
                    verifyRowCounts(sourceCount, encryptedDatabase)
                    encryptedDatabase.setTransactionSuccessful()
                    sourceCount
                } finally {
                    encryptedDatabase.endTransaction()
                }
            } finally {
                encrypted.close()
            }
        }

        private fun copyEntries(
            plain: PlainSQLiteDatabase,
            encrypted: SQLiteDatabase,
        ) {
            plain.query("entries", ENTRY_COLUMNS, null, null, null, null, null).use { cursor ->
                while (cursor.moveToNext()) {
                    encrypted.insertOrThrow("entries", null, cursor.toContentValues())
                }
            }
        }

        private fun copyMetadata(
            plain: PlainSQLiteDatabase,
            encrypted: SQLiteDatabase,
        ) {
            if (!hasTable(plain, "metadata")) return
            plain
                .query(
                    "metadata",
                    arrayOf("key", "value"),
                    null,
                    null,
                    null,
                    null,
                    null,
                )
                .use { cursor ->
                    while (cursor.moveToNext()) {
                        encrypted.insertOrThrow(
                            "metadata",
                            null,
                            ContentValues().apply {
                                put("key", cursor.getString(0))
                                put("value", cursor.getString(1))
                            },
                        )
                    }
                }
        }

        private fun verifyRowCounts(sourceCount: Int, encrypted: SQLiteDatabase) {
            val encryptedCount = countRows(encrypted, "entries")
            require(sourceCount == encryptedCount) {
                "database migration row count verification failed"
            }
        }

        private fun verifyMigratedDatabase(
            context: Context,
            legacyFile: File,
            passphrase: ByteArray,
            source: File,
            sourceCount: Int,
        ) {
            val verification = AccountDatabase(context, legacyFile, passphrase, source.name)
            try {
                require(verification.count(verification.openWritableDatabase()) == sourceCount) {
                    "database migration reopen verification failed"
                }
            } finally {
                verification.close()
            }
        }

        private fun rollbackMigration(source: File, recovery: File) {
            source.delete()
            if (recovery.exists()) move(recovery, source)
        }

        private fun cleanupTemporaryMigrationFile(temporary: File) {
            temporary.delete()
        }

        private fun hasTable(database: PlainSQLiteDatabase, table: String): Boolean =
            database
                .rawQuery(
                    "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?",
                    arrayOf(table),
                )
                .use { it.moveToFirst() }

        private fun countRows(database: PlainSQLiteDatabase, table: String): Int =
            database.rawQuery("SELECT COUNT(*) FROM $table", null).use {
                it.moveToFirst()
                it.getInt(0)
            }

        private fun countRows(database: SQLiteDatabase, table: String): Int =
            database.rawQuery("SELECT COUNT(*) FROM $table", null).use {
                it.moveToFirst()
                it.getInt(0)
            }

        private fun android.database.Cursor.toContentValues(): ContentValues =
            ContentValues().apply {
                put("id", getString(getColumnIndexOrThrow("id")))
                put("user", getString(getColumnIndexOrThrow("user")))
                put(
                    "user_normalized",
                    getString(getColumnIndexOrThrow("user_normalized")),
                )
                put("pass", getString(getColumnIndexOrThrow("pass")))
                put("pinned", getInt(getColumnIndexOrThrow("pinned")))
                val lastUsedIndex = getColumnIndexOrThrow("last_used_at")
                if (isNull(lastUsedIndex)) {
                    putNull("last_used_at")
                } else {
                    put("last_used_at", getLong(lastUsedIndex))
                }
            }

        private fun move(source: File, destination: File) {
            try {
                Files.move(
                    source.toPath(),
                    destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (error: IOException) {
                throw IOException("database migration file operation failed", error)
            }
        }
    }
}
