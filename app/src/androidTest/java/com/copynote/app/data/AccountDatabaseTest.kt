package com.copynote.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.copynote.app.model.Entry
import java.io.File
import java.nio.charset.StandardCharsets
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountDatabaseTest {

    private lateinit var context: Context
    private lateinit var legacyFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("accounts.db")
        legacyFile = File(context.filesDir, "entries.yml")
        legacyFile.delete()
    }

    @After
    fun tearDown() {
        context.deleteDatabase("accounts.db")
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
    fun numericAccountPrefixSearchMatchesTheIndexedTextValue() {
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
        val exception =
            runCatching { SQLiteAccountRepository(context).page("", 0, 50) }.exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        assertEquals(
            StorageFailureReason.LOCAL_READ_FAILED,
            (exception as EntryStorageException).reason,
        )
        assertTrue(legacyFile.exists())
    }
}
