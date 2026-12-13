package com.copynote.app.data

import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.copynote.app.model.Entry
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

@RunWith(AndroidJUnit4::class)
class AccountDatabaseTest {

    private val databaseName = "accounts.db"
    private val keyPreferencesName = "encrypted_account_database"
    private lateinit var context: Context
    private lateinit var legacyFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(databaseName)
        File(context.getDatabasePath(databaseName).path + ".plaintext-recovery").delete()
        File(context.getDatabasePath(databaseName).path + ".encrypted.tmp").delete()
        context
            .getSharedPreferences(keyPreferencesName, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        legacyFile = File(context.filesDir, "entries.yml")
        legacyFile.delete()
    }

    @After
    fun tearDown() {
        context.deleteDatabase(databaseName)
        File(context.getDatabasePath(databaseName).path + ".plaintext-recovery").delete()
        File(context.getDatabasePath(databaseName).path + ".encrypted.tmp").delete()
        context
            .getSharedPreferences(keyPreferencesName, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        legacyFile.delete()
    }

    @Test
    fun migrationPreservesMetadataAndBoundedNavigation() {
        val entries =
            (0..60).map { index ->
                Entry(
                    id = "account-$index",
                    user = (5000 + index * 10).toString(),
                    pass = "pass-$index",
                    pinned = index == 10,
                    lastUsedAt = index.toLong(),
                )
            }
        legacyFile.writeText(YamlCodec.encode(entries), StandardCharsets.UTF_8)

        val repository = SQLiteAccountRepository(context)
        val page = repository.page("50", 0, 1)
        val window = repository.openWindow("account-10", 1)

        assertEquals(listOf("5000"), page.entries.map { it.user })
        assertTrue(page.hasNext)
        assertEquals("5010", window.entries[window.targetIndex].user)
        assertEquals(true, window.entries.first().pinned)
    }

    @Test
    fun pagedReadsSupportOffsetsWithoutBreakingLocalStorage() {
        val repository = SQLiteAccountRepository(context)
        repository.replaceAll(
            sequenceOf(
                Entry(id = "account-1", user = "alpha", pass = "a"),
                Entry(id = "account-2", user = "bravo", pass = "b"),
                Entry(id = "account-3", user = "charlie", pass = "c"),
            )
        )

        val page = repository.page("", offset = 1, limit = 1)

        assertEquals(listOf("bravo"), page.entries.map { it.user })
        assertEquals(3, page.totalMatches)
        assertTrue(page.hasNext)
    }

    @Test
    fun numericAccountPrefixSearchMatchesTheStoredTextValue() {
        val repository = SQLiteAccountRepository(context)
        repository.replaceAll(
            sequenceOf(
                Entry(id = "account-120", user = "120", pass = "secret"),
                Entry(id = "account-1200", user = "1200", pass = "other"),
            )
        )

        assertEquals(
            listOf("120", "1200"),
            repository.page("120", 0, 50).entries.map { it.user },
        )
    }

    @Test
    fun newDatabaseIsEncryptedAndReopensWithTheSameKey() {
        val entry =
            Entry(id = "account", user = "5010", pass = "secret", pinned = true, lastUsedAt = 9)

        SQLiteAccountRepository(context).save(entry)

        assertFalse(context.getDatabasePath(databaseName).readHeader().isPlaintextSqlite())
        assertEquals(entry, SQLiteAccountRepository(context).page("", 0, 50).entries.single())
    }

    @Test
    fun plaintextDatabaseMigrationPreservesRowsAndMetadata() {
        val entry =
            Entry(
                id = "legacy-account",
                user = "5010",
                pass = "secret",
                pinned = true,
                lastUsedAt = 99,
            )
        createPlaintextDatabase(entry)

        val migrated = SQLiteAccountRepository(context).page("", 0, 50).entries.single()

        assertEquals(entry, migrated)
        assertFalse(context.getDatabasePath(databaseName).readHeader().isPlaintextSqlite())
        assertFalse(
            File(context.getDatabasePath(databaseName).path + ".plaintext-recovery").exists()
        )
    }

    @Test
    fun migratedDatabaseReopensWithoutTheLegacySource() {
        val entry =
            Entry(
                id = "legacy-account",
                user = "5010",
                pass = "secret",
                pinned = true,
                lastUsedAt = 99,
            )
        createPlaintextDatabase(entry)

        SQLiteAccountRepository(context).page("", 0, 50)
        legacyFile.delete()

        val reopened = SQLiteAccountRepository(context).page("", 0, 50).entries.single()

        assertEquals(entry, reopened)
        assertFalse(
            File(context.getDatabasePath(databaseName).path + ".plaintext-recovery").exists()
        )
    }

    @Test
    fun rowMutationsSurviveReopeningTheDatabase() {
        val repository = SQLiteAccountRepository(context)
        val entry = Entry(id = "account", user = "5010", pass = "secret")
        repository.save(entry)
        repository.setPinned(entry.id, true)
        repository.markUsed(entry.id, 99)

        val reopened = SQLiteAccountRepository(context)
        val saved = reopened.page("", 0, 50).entries.single()

        assertEquals(entry.copy(pinned = true, lastUsedAt = 99), saved)
    }

    @Test
    fun failedMigrationKeepsLegacyFileAndClassifiesTheRead() {
        legacyFile.mkdir()
        val exception = runCatching {
            SQLiteAccountRepository(context).page("", 0, 50)
        }
            .exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        assertEquals(
            StorageFailureReason.LOCAL_READ_FAILED,
            (exception as EntryStorageException).reason,
        )
        assertTrue(legacyFile.exists())
    }

    @Test
    fun malformedLegacyYamlCanBeRepairedAndMigratedOnRetry() {
        val entry = Entry(id = "legacy-account", user = "5010", pass = "secret")
        legacyFile.writeText(
            """
            - user: "5010"
              pass: "unterminated
            """
                .trimIndent(),
            StandardCharsets.UTF_8,
        )

        val firstFailure = runCatching {
            SQLiteAccountRepository(context).page("", 0, 50)
        }
            .exceptionOrNull()

        assertTrue(firstFailure is EntryStorageException)
        legacyFile.writeText(YamlCodec.encode(listOf(entry)), StandardCharsets.UTF_8)

        assertEquals(
            listOf(entry),
            SQLiteAccountRepository(context).page("", 0, 50).entries,
        )
    }

    @Test
    fun legacyYamlMissingRequiredFieldCanBeRepairedAndMigratedOnRetry() {
        legacyFile.writeText(
            """
            - user: "5010"
            """
                .trimIndent(),
            StandardCharsets.UTF_8,
        )

        val firstFailure = runCatching {
            SQLiteAccountRepository(context).page("", 0, 50)
        }
            .exceptionOrNull()

        assertTrue(firstFailure is EntryStorageException)
        legacyFile.writeText(
            YamlCodec.encode(listOf(Entry(id = "legacy-account", user = "5010", pass = "secret"))),
            StandardCharsets.UTF_8,
        )

        assertEquals(1, SQLiteAccountRepository(context).page("", 0, 50).entries.size)
    }

    @Test
    fun failedDatabaseCopyKeepsPlaintextSourceAvailableForRetry() {
        val entry = Entry(id = "legacy-account", user = "5010", pass = "secret")
        createPlaintextDatabaseWithIncompleteMetadata(entry)

        val firstFailure = runCatching {
            SQLiteAccountRepository(context).page("", 0, 50)
        }
            .exceptionOrNull()

        assertTrue(firstFailure is EntryStorageException)
        assertTrue(context.getDatabasePath(databaseName).readHeader().isPlaintextSqlite())
        assertTrue(
            File(context.getDatabasePath(databaseName).path + ".encrypted.tmp").exists().not()
        )

        SQLiteDatabase.openDatabase(
                context.getDatabasePath(databaseName).path,
                null,
                SQLiteDatabase.OPEN_READWRITE,
            )
            .use { database ->
                database.execSQL(
                    "ALTER TABLE metadata ADD COLUMN value TEXT NOT NULL DEFAULT 'true'"
                )
            }

        assertEquals(
            listOf(entry),
            SQLiteAccountRepository(context).page("", 0, 50).entries,
        )
    }

    @Test
    fun existingEncryptedDatabaseRefusesToOpenWithoutItsWrappedKey() {
        SQLiteAccountRepository(context).save(Entry(id = "account", user = "5010", pass = "secret"))
        context
            .getSharedPreferences(keyPreferencesName, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        val exception = runCatching { SQLiteAccountRepository(context) }.exceptionOrNull()

        assertTrue(exception is DatabaseKeyException)
    }

    @Test
    fun backupPolicyDisablesBackupAndExcludesEncryptedState() {
        val applicationInfo = context.packageManager.getApplicationInfo(context.packageName, 0)
        assertFalse(applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0)

        val parser = context.resources.getXml(com.copynote.app.R.xml.backup_rules)
        val excludedPaths = mutableSetOf<String>()
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "exclude") {
                excludedPaths +=
                    parser.getAttributeValue(null, "domain") +
                        ":" +
                        parser.getAttributeValue(null, "path")
            }
        }
        parser.close()

        assertTrue(excludedPaths.contains("database:accounts.db"))
        assertTrue(excludedPaths.contains("sharedpref:encrypted_account_database.xml"))
    }

    private fun createPlaintextDatabase(entry: Entry) {
        val databaseFile = context.getDatabasePath(databaseName)
        databaseFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(databaseFile, null).use { database ->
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
            database.execSQL(
                "CREATE TABLE metadata (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)"
            )
            database.insertOrThrow(
                "entries",
                null,
                ContentValues().apply {
                    put("id", entry.id)
                    put("user", entry.user)
                    put("user_normalized", entry.user.lowercase(Locale.ROOT))
                    put("pass", entry.pass)
                    put("pinned", if (entry.pinned) 1 else 0)
                    put("last_used_at", entry.lastUsedAt)
                },
            )
            database.insertOrThrow(
                "metadata",
                null,
                ContentValues().apply {
                    put("key", "legacy_yaml_migrated")
                    put("value", "true")
                },
            )
        }
    }

    private fun createPlaintextDatabaseWithIncompleteMetadata(entry: Entry) {
        val databaseFile = context.getDatabasePath(databaseName)
        databaseFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(databaseFile, null).use { database ->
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
            database.execSQL("CREATE TABLE metadata (key TEXT PRIMARY KEY NOT NULL)")
            database.insertOrThrow(
                "entries",
                null,
                ContentValues().apply {
                    put("id", entry.id)
                    put("user", entry.user)
                    put("user_normalized", entry.user.lowercase(Locale.ROOT))
                    put("pass", entry.pass)
                    put("pinned", if (entry.pinned) 1 else 0)
                    put("last_used_at", entry.lastUsedAt)
                },
            )
            database.insertOrThrow(
                "metadata",
                null,
                ContentValues().apply { put("key", "legacy_yaml_migrated") },
            )
        }
    }

    private fun File.readHeader(): String =
        inputStream().use { input ->
            input.readBytes().take(16).toByteArray().toString(StandardCharsets.US_ASCII)
        }

    private fun String.isPlaintextSqlite(): Boolean = this == "SQLite format 3\u0000"
}
