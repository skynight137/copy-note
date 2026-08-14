package com.copynote.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.copynote.app.model.Entry
import java.io.File

internal class AccountDatabase(
    context: Context,
    private val legacyFile: File,
) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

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
        database.execSQL("CREATE INDEX entries_order ON entries(pinned, user_normalized, id)")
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
    }

    @Synchronized
    fun ensureMigrated(readLegacy: () -> Sequence<Entry>) {
        val database = writableDatabase
        if (isMigrationComplete(database)) return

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

    fun count(database: SQLiteDatabase = readableDatabase): Int =
        database.rawQuery("SELECT COUNT(*) FROM entries", null).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    fun queryPage(database: SQLiteDatabase, query: String, offset: Int, limit: Int): List<Entry> {
        val normalizedQuery = query.trim().lowercase(java.util.Locale.ROOT)
        val args =
            if (normalizedQuery.isEmpty()) {
                emptyArray()
            } else {
                arrayOf("${escapeLikePrefix(normalizedQuery)}%")
            }
        val selection =
            if (normalizedQuery.isEmpty()) null else "user_normalized LIKE ? ESCAPE '\\'"
        return database
            .query(
                "entries",
                ENTRY_COLUMNS,
                selection,
                args,
                null,
                null,
                ORDER_BY,
                "$limit OFFSET $offset",
            )
            .use { cursor -> cursor.toEntries() }
    }

    fun countMatches(database: SQLiteDatabase, query: String): Int {
        val normalizedQuery = query.trim().lowercase(java.util.Locale.ROOT)
        val selection =
            if (normalizedQuery.isEmpty()) null else "user_normalized LIKE ? ESCAPE '\\'"
        val args =
            if (normalizedQuery.isEmpty()) null
            else arrayOf("${escapeLikePrefix(normalizedQuery)}%")
        return database
            .query("entries", arrayOf("COUNT(*)"), selection, args, null, null, null)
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
                "pinned = 1",
                null,
                null,
                null,
                "user_normalized ASC, id ASC",
                limit.toString(),
            )
            .use { cursor -> cursor.toEntries() }

    fun find(database: SQLiteDatabase, id: String): Entry? =
        database
            .query("entries", ENTRY_COLUMNS, "id = ?", arrayOf(id), null, null, null, "1")
            .use { cursor -> cursor.toEntries().singleOrNull() }

    fun countBefore(database: SQLiteDatabase, entry: Entry): Int {
        val selection =
            """
            pinned > ? OR
            (pinned = ? AND user_normalized < ?) OR
            (pinned = ? AND user_normalized = ? AND id < ?)
            """
                .trimIndent()
        val args =
            arrayOf(
                if (entry.pinned) "0" else "1",
                if (entry.pinned) "1" else "0",
                entry.user.lowercase(java.util.Locale.ROOT),
                if (entry.pinned) "1" else "0",
                entry.user.lowercase(java.util.Locale.ROOT),
                entry.id,
            )
        return database
            .query("entries", arrayOf("COUNT(*)"), selection, args, null, null, null)
            .use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }
    }

    fun queryWindow(
        database: SQLiteDatabase,
        offset: Int,
        limit: Int,
    ): List<Entry> =
        database
            .query(
                "entries",
                ENTRY_COLUMNS,
                null,
                null,
                null,
                null,
                ORDER_BY,
                "$limit OFFSET $offset",
            )
            .use { cursor -> cursor.toEntries() }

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

    fun insert(database: SQLiteDatabase, entry: Entry) {
        database.insertOrThrow("entries", null, entry.toContentValues())
    }

    fun clear(database: SQLiteDatabase) {
        database.delete("entries", null, null)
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
            )
            .use { cursor -> cursor.moveToFirst() && cursor.getString(0) == "1" }

    private fun setMigrationComplete(database: SQLiteDatabase) {
        database.insertWithOnConflict(
            "metadata",
            null,
            ContentValues().apply {
                put("key", MIGRATION_KEY)
                put("value", "1")
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private fun Entry.toContentValues(): ContentValues =
        ContentValues().apply {
            put("id", id)
            put("user", user)
            put("user_normalized", user.lowercase(java.util.Locale.ROOT))
            put("pass", pass)
            put("pinned", if (pinned) 1 else 0)
            if (lastUsedAt == null) putNull("last_used_at") else put("last_used_at", lastUsedAt)
        }

    private fun android.database.Cursor.toEntries(): List<Entry> {
        val entries = ArrayList<Entry>(count)
        while (moveToNext()) {
            entries += toEntry()
        }
        return entries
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

    private fun escapeLikePrefix(value: String): String =
        value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    companion object {
        private const val DATABASE_NAME = "accounts.db"
        private const val DATABASE_VERSION = 2
        private const val MIGRATION_KEY = "legacy_yaml_migrated"
        private const val ORDER_BY = "pinned DESC, user_normalized ASC, id ASC"
        private val ENTRY_COLUMNS =
            arrayOf("id", "user", "user_normalized", "pass", "pinned", "last_used_at")
    }
}
