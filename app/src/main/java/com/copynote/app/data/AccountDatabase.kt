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
        val prefix = prefixSelection(query)
        return database
            .query(
                "entries",
                ENTRY_COLUMNS,
                prefix?.first,
                prefix?.second,
                null,
                null,
                ORDER_BY,
                "$limit OFFSET $offset",
            )
            .use { cursor -> cursor.toEntries() }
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
            user_normalized < ? OR
            (user_normalized = ? AND id < ?)
            """
                .trimIndent()
        val args =
            arrayOf(
                entry.user.lowercase(java.util.Locale.ROOT),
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

    companion object {
        private const val DATABASE_NAME = "accounts.db"
        private const val DATABASE_VERSION = 3
        private const val MIGRATION_KEY = "legacy_yaml_migrated"
        private const val ORDER_BY = "user_normalized ASC, id ASC"
        private val ENTRY_COLUMNS =
            arrayOf("id", "user", "user_normalized", "pass", "pinned", "last_used_at")
    }
}
