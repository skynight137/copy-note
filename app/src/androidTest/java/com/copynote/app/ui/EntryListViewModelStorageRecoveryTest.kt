package com.copynote.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.copynote.app.data.SQLiteAccountRepository
import com.copynote.app.model.Entry
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EntryListViewModelStorageRecoveryTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        clearDatabaseState()
    }

    @After
    fun tearDown() {
        clearDatabaseState()
    }

    @Test
    fun missingDatabaseKeyLeavesTheViewModelInBackupRecoveryState() = runBlocking {
        SQLiteAccountRepository(context).save(
            Entry(id = "account", user = "5010", pass = "secret")
        )
        clearDatabaseKey()

        val viewModel = EntryListViewModel(context as android.app.Application)

        withTimeout(5.seconds) {
            while (viewModel.notice.value?.action == null) {
                delay(20)
            }
        }

        assertNotNull(viewModel.notice.value)
        assertEquals(StorageRecoveryAction.IMPORT_BACKUP, viewModel.notice.value?.action)
        assertEquals(
            "Saved entries could not be opened. Import a YAML or CSV backup.",
            viewModel.notice.value?.text,
        )
    }

    private fun clearDatabaseState() {
        context.deleteDatabase(DATABASE_NAME)
        context
            .getSharedPreferences(KEY_PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    private fun clearDatabaseKey() {
        context
            .getSharedPreferences(KEY_PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    private companion object {
        const val DATABASE_NAME = "accounts.db"
        const val KEY_PREFERENCES_NAME = "encrypted_account_database"
    }
}