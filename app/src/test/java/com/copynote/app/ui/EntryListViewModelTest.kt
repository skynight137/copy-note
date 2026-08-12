package com.copynote.app.ui

import android.app.Application
import android.content.Context
import android.net.TestUri
import android.net.Uri
import com.copynote.app.data.EntryPersistence
import com.copynote.app.data.EntryStorageException
import com.copynote.app.data.FileFormat
import com.copynote.app.data.StorageFailureReason
import com.copynote.app.data.StorageOperation
import com.copynote.app.model.Entry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryListViewModelTest {

    private val application = Application()

    @Test
    fun `valid add creates an entry with trimmed user and persists it`() {
        val store = FakeEntryPersistence()
        val viewModel = viewModel(store = store)

        val result = viewModel.addEntry("  alice@example.test  ", " secret with spaces ")

        assertEquals(ValidationResult.Success, result)
        assertEquals(1, viewModel.entries.value.size)
        assertEquals("alice@example.test", viewModel.entries.value.single().user)
        assertEquals(" secret with spaces ", viewModel.entries.value.single().pass)
        assertEquals(viewModel.entries.value, store.savedEntries.last())
    }

    @Test
    fun `blank user is rejected with a field-level validation message`() {
        val store = FakeEntryPersistence()
        val viewModel = viewModel(store = store)

        val result = viewModel.addEntry("   ", "secret")

        assertEquals(ValidationResult.Invalid("User is required"), result)
        assertTrue(viewModel.entries.value.isEmpty())
        assertTrue(store.savedEntries.isEmpty())
    }

    @Test
    fun `blank password is rejected with a field-level validation message`() {
        val store = FakeEntryPersistence()
        val viewModel = viewModel(store = store)

        val result = viewModel.addEntry("alice@example.test", "   ")

        assertEquals(ValidationResult.Invalid("Password is required"), result)
        assertTrue(viewModel.entries.value.isEmpty())
        assertTrue(store.savedEntries.isEmpty())
    }

    @Test
    fun `update changes only the selected entry and preserves its metadata`() {
        val selected =
            Entry(
                id = "selected",
                user = "old@example.test",
                pass = "old secret",
                pinned = true,
                lastUsedAt = 1_725_000_000_123,
            )
        val other = Entry(id = "other", user = "other@example.test", pass = "other secret")
        val store = FakeEntryPersistence()
        val viewModel = viewModel(listOf(selected, other), store)

        val result = viewModel.updateEntry("selected", "  new@example.test  ", " new secret ")

        assertEquals(ValidationResult.Success, result)
        assertEquals(
            listOf(selected.copy(user = "new@example.test", pass = " new secret "), other),
            viewModel.entries.value,
        )
        assertEquals(viewModel.entries.value, store.savedEntries.last())
    }

    @Test
    fun `delete removes only the selected entry and persists the result`() {
        val selected = Entry(id = "selected", user = "selected@example.test", pass = "secret")
        val other = Entry(id = "other", user = "other@example.test", pass = "secret")
        val store = FakeEntryPersistence()
        val viewModel = viewModel(listOf(selected, other), store)

        viewModel.deleteEntry("selected")

        assertEquals(listOf(other), viewModel.entries.value)
        assertEquals(listOf(other), store.savedEntries.last())
    }

    @Test
    fun `deleting an unknown id is a no-op`() {
        val existing = Entry(id = "existing", user = "existing@example.test", pass = "secret")
        val store = FakeEntryPersistence()
        val viewModel = viewModel(listOf(existing), store)

        viewModel.deleteEntry("missing")

        assertEquals(listOf(existing), viewModel.entries.value)
        assertTrue(store.savedEntries.isEmpty())
    }

    @Test
    fun `visible entries put pinned rows first and filter users case insensitively`() {
        val entries =
            listOf(
                Entry(id = "zeta", user = "zeta@example.test", pass = "zeta-pass"),
                Entry(id = "alpha", user = "alpha@example.test", pass = "alpha-pass"),
                Entry(
                    id = "pinned",
                    user = "pinned@example.test",
                    pass = "pinned-pass",
                    pinned = true,
                ),
            )
        val viewModel = viewModel(initialEntries = entries)

        assertEquals(listOf("pinned", "alpha", "zeta"), viewModel.visibleEntries.map { it.id })

        viewModel.setQuery("ALPHA")

        assertEquals(listOf("alpha"), viewModel.visibleEntries.map { it.id })
        assertEquals(entries, viewModel.entries.value)
    }

    @Test
    fun `copying an entry updates only its last used timestamp and message`() {
        val entries =
            listOf(
                Entry(id = "zeta", user = "zeta@example.test", pass = "zeta-pass"),
                Entry(id = "alpha", user = "alpha@example.test", pass = "alpha-pass"),
            )
        val store = FakeEntryPersistence()
        val clipboard = FakeClipboard()
        val viewModel = viewModel(entries, store, clipboard)

        viewModel.copyPass("alpha", application)

        val copied = viewModel.entries.value
        assertNull(copied.first { it.id == "zeta" }.lastUsedAt)
        assertNotNull(copied.first { it.id == "alpha" }.lastUsedAt)
        assertEquals("Copied", viewModel.message.value)
        assertTrue(store.savedEntries.last().any { it.id == "alpha" && it.lastUsedAt != null })
        assertTrue(clipboard.wasUsed)
    }

    @Test
    fun `replace import discards existing entries and persists imported rows`() {
        val imported = listOf(Entry(id = "imported", user = "imported@example.test", pass = "pass"))
        val store = FakeEntryPersistence(importedEntries = imported)
        val viewModel =
            viewModel(
                initialEntries =
                    listOf(Entry(id = "old", user = "old@example.test", pass = "pass")),
                store = store,
            )

        viewModel.importFrom(TestUri(), FileFormat.YAML, merge = false)

        assertEquals(imported, viewModel.entries.value)
        assertEquals(imported, store.savedEntries.last())
    }

    @Test
    fun `merge import appends imported rows and persists the combined list`() {
        val existing = Entry(id = "old", user = "old@example.test", pass = "pass")
        val imported = Entry(id = "imported", user = "imported@example.test", pass = "pass")
        val store = FakeEntryPersistence(importedEntries = listOf(imported))
        val viewModel = viewModel(initialEntries = listOf(existing), store = store)

        viewModel.importFrom(TestUri(), FileFormat.CSV, merge = true)

        assertEquals(listOf(existing, imported), viewModel.entries.value)
        assertEquals(listOf(existing, imported), store.savedEntries.last())
    }

    @Test
    fun `storage failure surfaces a generic message without sensitive details`() {
        val viewModel =
            viewModel(
                initialEntries = listOf(Entry(user = "alice@example.test", pass = "secret")),
                store = FailingEntryPersistence(),
            )

        viewModel.addEntry("bob@example.test", "new secret")

        assertEquals("Unable to access local storage", viewModel.message.value)
    }

    @Test
    fun `initial storage failure surfaces a generic message without exposing the cause`() {
        val viewModel =
            EntryListViewModel(
                application = application,
                store = FailingLoadEntryPersistence(),
                dispatcher = Dispatchers.Unconfined,
            )

        assertEquals("Unable to access local storage", viewModel.message.value)
    }

    @Test
    fun `keystore failure explains that encrypted storage is unavailable`() {
        val viewModel = failingLoadViewModel(StorageFailureReason.KEYSTORE_UNAVAILABLE)

        assertSafeNotice(
            "Encrypted local storage is unavailable. Restart the app and try again.",
            viewModel.message.value,
        )
    }

    @Test
    fun `unreadable encrypted data explains how to recover from backup`() {
        val viewModel = failingLoadViewModel(StorageFailureReason.ENCRYPTED_DATA_UNREADABLE)

        assertSafeNotice(
            "Saved entries could not be opened. Import a YAML or CSV backup.",
            viewModel.message.value,
        )
    }

    @Test
    fun `legacy migration failure explains that original data was kept`() {
        val viewModel = failingLoadViewModel(StorageFailureReason.LEGACY_MIGRATION_FAILED)

        assertSafeNotice(
            "Existing local data could not be migrated. Your original data was kept.",
            viewModel.message.value,
        )
    }

    @Test
    fun `encrypted write failure explains that entries were not saved`() {
        val viewModel =
            viewModel(
                initialEntries = listOf(Entry(user = "alice@example.test", pass = "secret")),
                store =
                    FailingEntryPersistence(
                        saveFailure = storageFailure(StorageFailureReason.ENCRYPTED_WRITE_FAILED)
                    ),
            )

        viewModel.addEntry("bob@example.test", "new secret")

        assertSafeNotice("Entries could not be saved. Try again.", viewModel.message.value)
    }

    @Test
    fun `backup read failure explains that another file is required`() {
        val viewModel =
            viewModel(
                store =
                    FailingEntryPersistence(
                        importFailure = storageFailure(StorageFailureReason.BACKUP_READ_FAILED)
                    )
            )

        viewModel.importFrom(TestUri(), FileFormat.YAML, merge = false)

        assertSafeNotice(
            "The backup could not be opened. Choose another file.",
            viewModel.message.value,
        )
    }

    @Test
    fun `backup write failure explains that another location is required`() {
        val viewModel =
            viewModel(
                store =
                    FailingEntryPersistence(
                        exportFailure = storageFailure(StorageFailureReason.BACKUP_WRITE_FAILED)
                    )
            )

        viewModel.exportTo(TestUri(), FileFormat.CSV)

        assertSafeNotice(
            "The backup could not be written. Choose another location.",
            viewModel.message.value,
        )
    }

    @Test
    fun `debug log export includes storage events without entry credentials`() {
        val store = FakeEntryPersistence()
        val viewModel =
            viewModel(
                initialEntries = listOf(Entry(user = "alice@example.test", pass = "secret")),
                store = store,
            )

        viewModel.addEntry("bob@example.test", "new secret")
        viewModel.exportDebugLog(TestUri())

        val debugLog = store.exportedDebugLog.orEmpty()
        assertTrue(debugLog.contains("save requested"))
        assertTrue(debugLog.contains("save succeeded"))
        assertTrue(debugLog.contains("debug log export requested"))
        assertFalse(debugLog.contains("alice@example.test"))
        assertFalse(debugLog.contains("secret"))
    }

    @Test
    fun `debug log export includes safe storage failure details`() {
        val store =
            FailingEntryPersistence(
                saveFailure =
                    EntryStorageException(
                        operation = StorageOperation.SAVE,
                        reason = StorageFailureReason.ENCRYPTED_WRITE_FAILED,
                        cause = IllegalStateException("filesystem write failed"),
                    )
            )
        val viewModel =
            viewModel(
                initialEntries = listOf(Entry(user = "alice@example.test", pass = "secret")),
                store = store,
            )

        viewModel.addEntry("bob@example.test", "new secret")
        viewModel.exportDebugLog(TestUri())

        val debugLog = store.exportedDebugLog.orEmpty()
        assertTrue(debugLog.contains("save failed"))
        assertTrue(debugLog.contains("ENCRYPTED_WRITE_FAILED"))
        assertTrue(debugLog.contains("filesystem write failed"))
        assertFalse(debugLog.contains("alice@example.test"))
        assertFalse(debugLog.contains("secret"))
    }

    @Test
    fun `unreadable encrypted data offers the import backup recovery action`() {
        val viewModel = failingLoadViewModel(StorageFailureReason.ENCRYPTED_DATA_UNREADABLE)

        assertEquals(
            StorageRecoveryAction.IMPORT_BACKUP,
            viewModel.notice.value?.action,
        )
        assertEquals(
            "Saved entries could not be opened. Import a YAML or CSV backup.",
            viewModel.notice.value?.text,
        )
        assertEquals("Import backup", StorageRecoveryAction.IMPORT_BACKUP.label)
    }

    @Test
    fun `legacy migration failure offers the import backup recovery action`() {
        val viewModel = failingLoadViewModel(StorageFailureReason.LEGACY_MIGRATION_FAILED)

        assertEquals(StorageRecoveryAction.IMPORT_BACKUP, viewModel.notice.value?.action)
    }

    @Test
    fun `encrypted write failure does not offer a recovery action`() {
        val viewModel =
            viewModel(
                initialEntries = listOf(Entry(user = "alice@example.test", pass = "secret")),
                store =
                    FailingEntryPersistence(
                        saveFailure = storageFailure(StorageFailureReason.ENCRYPTED_WRITE_FAILED)
                    ),
            )

        viewModel.addEntry("bob@example.test", "new secret")

        assertEquals(null, viewModel.notice.value?.action)
    }

    @Test
    fun `rapid mutations serialize writes and persist the latest snapshot`() {
        val store = BlockingEntryPersistence()
        val executor = Executors.newFixedThreadPool(2)
        val dispatcher = executor.asCoroutineDispatcher()
        try {
            val viewModel =
                EntryListViewModel(
                    application = application,
                    store = store,
                    dispatcher = dispatcher,
                    initialEntries = emptyList(),
                )

            viewModel.addEntry("first@example.test", "first secret")
            assertTrue(store.firstWriteStarted.await(2, TimeUnit.SECONDS))

            viewModel.addEntry("second@example.test", "second secret")
            store.secondWriteStarted.await(250, TimeUnit.MILLISECONDS)
            store.releaseFirstWrite.countDown()

            assertTrue(store.allWritesFinished.await(2, TimeUnit.SECONDS))
            assertEquals(1, store.maxActiveWrites)
            assertEquals(viewModel.entries.value, store.savedEntries.last())
        } finally {
            dispatcher.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun `android view model factory can construct the view model from an application`() {
        val constructor =
            EntryListViewModel::class.java.constructors.singleOrNull { candidate ->
                candidate.parameterTypes.contentEquals(arrayOf(Application::class.java))
            }

        assertNotNull(constructor)
    }

    private fun failingLoadViewModel(reason: StorageFailureReason): EntryListViewModel =
        EntryListViewModel(
            application = application,
            store = FailingEntryPersistence(loadFailure = storageFailure(reason)),
            dispatcher = Dispatchers.Unconfined,
        )

    private fun storageFailure(reason: StorageFailureReason): EntryStorageException =
        EntryStorageException(
            operation =
                when (reason) {
                    StorageFailureReason.KEYSTORE_UNAVAILABLE,
                    StorageFailureReason.ENCRYPTED_DATA_UNREADABLE -> StorageOperation.LOAD
                    StorageFailureReason.LEGACY_MIGRATION_FAILED -> StorageOperation.MIGRATE
                    StorageFailureReason.ENCRYPTED_WRITE_FAILED -> StorageOperation.SAVE
                    StorageFailureReason.BACKUP_READ_FAILED -> StorageOperation.BACKUP_READ
                    StorageFailureReason.BACKUP_WRITE_FAILED -> StorageOperation.BACKUP_WRITE
                    StorageFailureReason.LEGACY_DELETE_FAILED -> StorageOperation.LOAD
                },
            reason = reason,
            cause = IllegalStateException("fixture alice@example.test secret"),
        )

    private fun assertSafeNotice(expected: String, actual: String?) {
        assertEquals(expected, actual)
        assertFalse(actual.orEmpty().contains("alice@example.test"))
        assertFalse(actual.orEmpty().contains("secret"))
        assertFalse(actual.orEmpty().contains("IllegalStateException"))
    }

    private fun viewModel(
        initialEntries: List<Entry> = emptyList(),
        store: EntryPersistence = FakeEntryPersistence(),
        clipboard: FakeClipboard = FakeClipboard(),
    ): EntryListViewModel =
        EntryListViewModel(
            application = application,
            store = store,
            clipboard = clipboard,
            dispatcher = Dispatchers.Unconfined,
            initialEntries = initialEntries,
        )

    private class FakeEntryPersistence(private val importedEntries: List<Entry> = emptyList()) :
        EntryPersistence {
        val savedEntries = mutableListOf<List<Entry>>()
        var exportedDebugLog: String? = null

        override fun load(): List<Entry> = emptyList()

        override fun save(entries: List<Entry>) {
            savedEntries += entries
        }

        override fun importFrom(uri: Uri, format: FileFormat): List<Entry> = importedEntries

        override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) = Unit

        override fun exportDebugLog(uri: Uri, log: String) {
            exportedDebugLog = log
        }
    }

    private class FakeClipboard : ClipboardGateway {
        var wasUsed = false

        override fun copy(context: Context, label: String, text: String) {
            wasUsed = true
        }
    }

    private class BlockingEntryPersistence : EntryPersistence {
        val firstWriteStarted = CountDownLatch(1)
        val secondWriteStarted = CountDownLatch(1)
        val releaseFirstWrite = CountDownLatch(1)
        val allWritesFinished = CountDownLatch(2)
        val savedEntries = mutableListOf<List<Entry>>()
        var maxActiveWrites = 0
            private set

        private val writeCount = AtomicInteger()
        private var activeWrites = 0

        override fun load(): List<Entry> = emptyList()

        override fun save(entries: List<Entry>) {
            val writeNumber =
                synchronized(this) {
                    activeWrites += 1
                    maxActiveWrites = maxOf(maxActiveWrites, activeWrites)
                    writeCount.incrementAndGet()
                }
            try {
                if (writeNumber == 1) {
                    firstWriteStarted.countDown()
                    releaseFirstWrite.await(2, TimeUnit.SECONDS)
                } else {
                    secondWriteStarted.countDown()
                }
                synchronized(this) { savedEntries += entries.toList() }
            } finally {
                synchronized(this) { activeWrites -= 1 }
                allWritesFinished.countDown()
            }
        }

        override fun importFrom(uri: Uri, format: FileFormat): List<Entry> = emptyList()

        override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit
    }

    private class FailingEntryPersistence(
        private val loadFailure: EntryStorageException? = null,
        private val saveFailure: Exception? =
            IllegalStateException("secret should not reach the UI"),
        private val importFailure: EntryStorageException? = null,
        private val exportFailure: EntryStorageException? = null,
    ) : EntryPersistence {
        var exportedDebugLog: String? = null

        override fun load(): List<Entry> {
            loadFailure?.let { throw it }
            return emptyList()
        }

        override fun save(entries: List<Entry>) {
            saveFailure?.let { throw it }
        }

        override fun importFrom(uri: Uri, format: FileFormat): List<Entry> {
            importFailure?.let { throw it }
            return emptyList()
        }

        override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) {
            exportFailure?.let { throw it }
        }

        override fun exportDebugLog(uri: Uri, log: String) {
            exportedDebugLog = log
            exportFailure?.let { throw it }
        }
    }

    private class FailingLoadEntryPersistence : EntryPersistence {
        override fun load(): List<Entry> {
            throw IllegalStateException("secret should not reach the UI")
        }

        override fun save(entries: List<Entry>) = Unit

        override fun importFrom(uri: Uri, format: FileFormat): List<Entry> = emptyList()

        override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit
    }
}
