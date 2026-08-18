package com.copynote.app.ui

import android.app.Application
import android.content.ClipDescription
import android.content.Context
import android.net.TestUri
import android.net.Uri
import com.copynote.app.data.AccountPage
import com.copynote.app.data.AccountRepository
import com.copynote.app.data.AccountWindow
import com.copynote.app.data.BackupImportPreview
import com.copynote.app.data.BackupImportRow
import com.copynote.app.data.EntryPersistence
import com.copynote.app.data.EntryStorageException
import com.copynote.app.data.FileFormat
import com.copynote.app.data.StorageFailureReason
import com.copynote.app.data.StorageOperation
import com.copynote.app.debug.DebugLogMetadata
import com.copynote.app.debug.logLines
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

@Suppress("DEPRECATION")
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
    fun `failed add keeps visible rows unchanged`() {
        val existing = Entry(id = "existing", user = "existing@example.test", pass = "secret")
        val store = FailingEntryPersistence()
        val viewModel = viewModel(listOf(existing), store)

        viewModel.addEntry("bob@example.test", "new secret")

        assertEquals(listOf(existing), viewModel.entries.value)
        assertTrue(store.savedEntries.isEmpty())
        assertEquals("Unable to access local storage", viewModel.message.value)
    }

    @Test
    fun `failed update keeps visible rows unchanged`() {
        val selected = Entry(id = "selected", user = "selected@example.test", pass = "secret")
        val other = Entry(id = "other", user = "other@example.test", pass = "secret")
        val store = FailingEntryPersistence()
        val viewModel = viewModel(listOf(selected, other), store)

        viewModel.updateEntry("selected", "updated@example.test", "updated secret")

        assertEquals(listOf(selected, other), viewModel.entries.value)
        assertTrue(store.savedEntries.isEmpty())
        assertEquals("Unable to access local storage", viewModel.message.value)
    }

    @Test
    fun `failed delete keeps visible rows unchanged`() {
        val selected = Entry(id = "selected", user = "selected@example.test", pass = "secret")
        val other = Entry(id = "other", user = "other@example.test", pass = "secret")
        val store = FailingEntryPersistence()
        val viewModel = viewModel(listOf(selected, other), store)

        viewModel.deleteEntry("selected")

        assertEquals(listOf(selected, other), viewModel.entries.value)
        assertTrue(store.savedEntries.isEmpty())
        assertEquals("Unable to access local storage", viewModel.message.value)
    }

    @Test
    fun `failed toggle pin keeps visible rows unchanged`() {
        val selected = Entry(id = "selected", user = "selected@example.test", pass = "secret")
        val other = Entry(id = "other", user = "other@example.test", pass = "secret", pinned = true)
        val store = FailingEntryPersistence()
        val viewModel = viewModel(listOf(selected, other), store)

        viewModel.togglePin("selected")

        assertEquals(listOf(selected, other), viewModel.entries.value)
        assertEquals(listOf(other), viewModel.pinnedEntries.value)
        assertTrue(store.savedEntries.isEmpty())
        assertEquals("Unable to access local storage", viewModel.message.value)
    }

    @Test
    fun `failed copy marks used keeps visible rows unchanged`() {
        val selected = Entry(id = "selected", user = "selected@example.test", pass = "secret")
        val store = FailingEntryPersistence()
        val clipboard = FakeClipboard()
        val viewModel = viewModel(listOf(selected), store, clipboard)

        viewModel.copyPass("selected", application)

        assertEquals(listOf(selected), viewModel.entries.value)
        assertTrue(store.savedEntries.isEmpty())
        assertEquals("Unable to access local storage", viewModel.message.value)
        assertTrue(clipboard.wasUsed)
    }

    @Test
    fun `page read started before save cannot replace the saved visible row`() {
        val existing = Entry(id = "existing", user = "existing@example.test", pass = "secret")
        val saved = Entry(id = "saved", user = "saved@example.test", pass = "new secret")
        val repository = DeferredPageRepository(existing)
        val dispatcher = Executors.newFixedThreadPool(2).asCoroutineDispatcher()
        val viewModel =
            EntryListViewModel(
                application = application,
                repository = repository,
                clipboard = FakeClipboard(),
                dispatcher = dispatcher,
                initialEntries = null,
            )

        try {
            assertTrue(repository.firstPageStarted.await(2, TimeUnit.SECONDS))

            viewModel.addEntry(saved.user, saved.pass)

            assertTrue(repository.saveFinished.await(2, TimeUnit.SECONDS))
            assertTrue(
                "visible=${viewModel.visibleEntries.map { it.user }}",
                eventually(2_000) {
                    viewModel.visibleEntries.map { it.user } == listOf(existing.user, saved.user)
                },
            )

            repository.releaseFirstPage.countDown()
            assertTrue(repository.firstPageReturned.await(2, TimeUnit.SECONDS))
            assertFalse(eventually(2_000) { viewModel.visibleEntries == listOf(existing) })
        } finally {
            dispatcher.close()
        }
    }

    @Test
    fun `page started during save cannot replace the saved visible row`() {
        val existing = Entry(id = "existing", user = "existing@example.test", pass = "secret")
        val saved = Entry(id = "saved", user = "saved@example.test", pass = "new secret")
        val repository = PageDuringSaveRepository(existing)
        val dispatcher = Executors.newFixedThreadPool(2).asCoroutineDispatcher()
        val viewModel =
            EntryListViewModel(
                application = application,
                repository = repository,
                clipboard = FakeClipboard(),
                dispatcher = dispatcher,
                initialEntries = listOf(existing),
            )

        try {
            viewModel.addEntry(saved.user, saved.pass)
            assertTrue(repository.saveStarted.await(2, TimeUnit.SECONDS))

            viewModel.setQuery("")
            assertTrue(repository.pageStartedDuringSave.await(2, TimeUnit.SECONDS))

            repository.releaseSave.countDown()
            assertTrue(repository.saveFinished.await(2, TimeUnit.SECONDS))
            repository.releasePage.countDown()
            assertTrue(repository.refreshPageStarted.await(2, TimeUnit.SECONDS))

            assertTrue(
                "visible=${viewModel.visibleEntries.map { it.id }} calls=${repository.pageCallCount}",
                eventually(2_000) {
                    viewModel.visibleEntries.map { it.user } == listOf(existing.user, saved.user)
                },
            )
        } finally {
            repository.releaseSave.countDown()
            repository.releasePage.countDown()
            dispatcher.close()
        }
    }

    @Test
    fun `page started during import cannot replace the imported visible rows`() {
        val existing = Entry(id = "existing", user = "existing@example.test", pass = "secret")
        val imported = Entry(id = "imported", user = "imported@example.test", pass = "new secret")
        val repository = PageDuringReplaceRepository(existing, imported)
        val dispatcher = Executors.newFixedThreadPool(2).asCoroutineDispatcher()
        val viewModel =
            EntryListViewModel(
                application = application,
                repository = repository,
                clipboard = FakeClipboard(),
                dispatcher = dispatcher,
                initialEntries = listOf(existing),
            )

        try {
            viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = false)
            assertTrue(
                eventually(2_000) {
                    viewModel.importPreview.value is ImportPreviewState.Ready
                }
            )
            viewModel.setReplaceConfirmed(true)
            viewModel.confirmImport()
            assertTrue(repository.replaceStarted.await(2, TimeUnit.SECONDS))

            viewModel.setQuery("")
            assertTrue(repository.pageStartedDuringImport.await(2, TimeUnit.SECONDS))

            repository.releaseReplace.countDown()
            assertTrue(repository.replaceFinished.await(2, TimeUnit.SECONDS))
            repository.releasePage.countDown()
            assertTrue(repository.refreshPageStarted.await(2, TimeUnit.SECONDS))

            assertTrue(
                eventually(2_000) {
                    viewModel.visibleEntries.map { it.user } == listOf(imported.user)
                }
            )
        } finally {
            repository.releaseReplace.countDown()
            repository.releasePage.countDown()
            dispatcher.close()
        }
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
    fun `visible entries keep username order and filter users case insensitively`() {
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

        assertEquals(listOf("alpha", "pinned", "zeta"), viewModel.visibleEntries.map { it.id })

        viewModel.setQuery("ALPHA")

        assertEquals(listOf("alpha"), viewModel.visibleEntries.map { it.id })
        assertEquals(entries, viewModel.entries.value)
    }

    @Test
    fun `opening a quick access entry preserves ordered rows and loads through the target`() {
        val entries =
            (0..50).map { index ->
                Entry(
                    id = "account-$index",
                    user = "account-%03d@example.test".format(index),
                    pass = "password-$index",
                    pinned = index == 50,
                )
            }
        val viewModel =
            EntryListViewModel(
                application = application,
                repository = PagedAccountRepository(entries),
                clipboard = FakeClipboard(),
                dispatcher = Dispatchers.Unconfined,
            )

        viewModel.openEntry("account-50")

        assertEquals(entries.map(Entry::id), viewModel.visibleEntries.map(Entry::id))
        assertEquals("", viewModel.query.value)
        assertEquals("account-50", viewModel.page.value.openedId)
        assertEquals(50, viewModel.page.value.openedIndex)
        assertFalse(viewModel.page.value.isLoading)
    }

    @Test
    fun `quick access open interrupted by pin mutation keeps the loaded window stable`() {
        val entries =
            (0..124).map { index ->
                Entry(
                    id = "account-$index",
                    user = "account-%03d@example.test".format(index),
                    pass = "password-$index",
                    pinned = index == 120,
                )
            }
        val repository =
            DeferredQuickAccessRepository(
                entries = entries.toMutableList(),
                targetId = "account-120",
                refreshId = "account-45",
            )
        val dispatcher = Executors.newFixedThreadPool(2).asCoroutineDispatcher()
        val viewModel =
            EntryListViewModel(
                application = application,
                repository = repository,
                clipboard = FakeClipboard(),
                dispatcher = dispatcher,
                initialEntries = null,
            )

        try {
            assertTrue(repository.firstPageFinished.await(2, TimeUnit.SECONDS))
            assertTrue(
                eventually(2_000) {
                    !viewModel.page.value.isLoading && viewModel.page.value.hasNext
                }
            )

            viewModel.loadNextPage()
            assertTrue(repository.secondPageStarted.await(2, TimeUnit.SECONDS))
            repository.releaseSecondPage.countDown()
            assertTrue(repository.secondPageFinished.await(2, TimeUnit.SECONDS))
            val expectedLoadedIds = entries.sortedBy(Entry::user).take(100).map(Entry::id)
            assertTrue(
                eventually(2_000) {
                    !viewModel.page.value.isLoading &&
                        viewModel.visibleEntries.map(Entry::id) == expectedLoadedIds
                }
            )
            val loadedIds = viewModel.visibleEntries.map(Entry::id)
            assertTrue(loadedIds.none { it == "account-120" })

            viewModel.openEntry("account-120")
            assertTrue(repository.targetLookupStarted.await(2, TimeUnit.SECONDS))
            assertTrue(viewModel.page.value.isLoading)
            assertEquals("account-120", viewModel.page.value.openedId)
            assertNull(viewModel.page.value.openedIndex)

            viewModel.togglePin("account-45")
            assertTrue(repository.refreshStarted.await(2, TimeUnit.SECONDS))
            repository.releaseMutationRefresh.countDown()
            assertTrue(repository.mutationRefreshFinished.await(2, TimeUnit.SECONDS))
            assertTrue(
                eventually(2_000) {
                    viewModel.visibleEntries.map(Entry::id) == loadedIds &&
                        viewModel.visibleEntries.size == loadedIds.size &&
                        !viewModel.page.value.isLoading &&
                        viewModel.page.value.openedId == null &&
                        viewModel.page.value.openedIndex == null
                }
            )

            assertTrue(repository.refreshFinished.await(2, TimeUnit.SECONDS))
            assertTrue(
                eventually(2_000) {
                    viewModel.visibleEntries.map(Entry::id) == loadedIds &&
                        viewModel.visibleEntries.size == loadedIds.size &&
                        !viewModel.page.value.isLoading &&
                        viewModel.page.value.openedId == null &&
                        viewModel.page.value.openedIndex == null
                }
            )

            repository.releaseTargetLookup.countDown()
            assertTrue(repository.targetLookupFinished.await(2, TimeUnit.SECONDS))

            assertTrue(
                eventually(2_000) {
                    viewModel.visibleEntries.map(Entry::id) == loadedIds &&
                        viewModel.visibleEntries.size == loadedIds.size &&
                        !viewModel.page.value.isLoading &&
                        viewModel.page.value.openedId == null &&
                        viewModel.page.value.openedIndex == null
                }
            )
        } finally {
            repository.releaseTargetLookup.countDown()
            repository.releaseSecondPage.countDown()
            dispatcher.close()
        }
    }

    @Test
    fun `opening the same quick access entry creates a new navigation request`() {
        val entries =
            (0..50).map { index ->
                Entry(
                    id = "account-$index",
                    user = "account-%03d@example.test".format(index),
                    pass = "password-$index",
                    pinned = index == 50,
                )
            }
        val viewModel =
            EntryListViewModel(
                application = application,
                repository = PagedAccountRepository(entries),
                clipboard = FakeClipboard(),
                dispatcher = Dispatchers.Unconfined,
            )

        viewModel.openEntry("account-50")
        val firstRequest = viewModel.page.value.openRequestId

        viewModel.openEntry("account-50")

        assertTrue(viewModel.page.value.openRequestId > firstRequest)
        assertEquals(50, viewModel.page.value.openedIndex)
    }

    @Test
    fun `pinning preserves the loaded main list order and range`() {
        val entries =
            (0..99).map { index ->
                Entry(
                    id = "account-$index",
                    user = "account-%03d@example.test".format(index),
                    pass = "password-$index",
                )
            }
        val viewModel =
            EntryListViewModel(
                application = application,
                repository = PagedAccountRepository(entries),
                clipboard = FakeClipboard(),
                dispatcher = Dispatchers.Unconfined,
            )

        viewModel.loadNextPage()
        val loadedIds = viewModel.visibleEntries.map(Entry::id)

        viewModel.togglePin("account-75")

        assertEquals(loadedIds, viewModel.visibleEntries.map(Entry::id))
        assertEquals(100, viewModel.visibleEntries.size)
        assertTrue(viewModel.visibleEntries.first { it.id == "account-75" }.pinned)
    }

    @Test
    fun `mutation reload does not add a non matching row to the active search`() {
        val existing = Entry(id = "existing", user = "alice@example.test", pass = "secret")
        val viewModel = viewModel(initialEntries = listOf(existing))

        viewModel.setQuery("alice")
        viewModel.addEntry("bob@example.test", "new secret")

        assertEquals(listOf(existing), viewModel.visibleEntries)
        assertEquals(
            listOf("alice@example.test", "bob@example.test"),
            viewModel.entries.value.map { it.user },
        )
    }

    @Test
    fun `stale next page cannot replace a newer search result`() {
        val initial = Entry(id = "initial", user = "initial@example.test", pass = "secret")
        val stale = Entry(id = "stale", user = "stale@example.test", pass = "secret")
        val fresh = Entry(id = "fresh", user = "needle@example.test", pass = "secret")
        val repository = DeferredContinuationRepository(initial, stale, fresh)
        val executor = Executors.newFixedThreadPool(3)
        val dispatcher = executor.asCoroutineDispatcher()
        val viewModel =
            EntryListViewModel(
                application = application,
                repository = repository,
                clipboard = FakeClipboard(),
                dispatcher = dispatcher,
                initialEntries = null,
            )

        try {
            assertTrue(repository.initialPageFinished.await(2, TimeUnit.SECONDS))
            assertTrue(eventually(2_000) { viewModel.page.value.hasNext })

            viewModel.loadNextPage()
            assertTrue(repository.continuationStarted.await(2, TimeUnit.SECONDS))

            viewModel.setQuery("needle")
            assertTrue(
                eventually(2_000) {
                    viewModel.visibleEntries == listOf(fresh)
                }
            )

            repository.releaseContinuation.countDown()
            assertTrue(repository.continuationFinished.await(2, TimeUnit.SECONDS))
            assertEquals(listOf(fresh), viewModel.visibleEntries)
        } finally {
            dispatcher.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun `cancelled import preview cannot publish after cancellation`() {
        val repository = DeferredImportRepository()
        val executor = Executors.newFixedThreadPool(2)
        val dispatcher = executor.asCoroutineDispatcher()
        val viewModel =
            EntryListViewModel(
                application = application,
                repository = repository,
                clipboard = FakeClipboard(),
                dispatcher = dispatcher,
                initialEntries = null,
            )

        try {
            viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = true)
            assertTrue(repository.firstPreviewStarted.await(2, TimeUnit.SECONDS))

            viewModel.cancelImport()
            repository.releaseFirstPreview.countDown()
            assertTrue(repository.firstPreviewFinished.await(2, TimeUnit.SECONDS))
            executor.shutdown()
            assertTrue(executor.awaitTermination(2, TimeUnit.SECONDS))

            assertNull(viewModel.importPreview.value)
        } finally {
            dispatcher.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun `newer import preview wins over an older deferred preview`() {
        val repository = DeferredImportRepository()
        val executor = Executors.newFixedThreadPool(3)
        val dispatcher = executor.asCoroutineDispatcher()
        val viewModel =
            EntryListViewModel(
                application = application,
                repository = repository,
                clipboard = FakeClipboard(),
                dispatcher = dispatcher,
                initialEntries = null,
            )

        try {
            viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = true)
            assertTrue(repository.firstPreviewStarted.await(2, TimeUnit.SECONDS))

            viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = true)
            assertTrue(repository.secondPreviewStarted.await(2, TimeUnit.SECONDS))

            repository.releaseSecondPreview.countDown()
            assertTrue(repository.secondPreviewFinished.await(2, TimeUnit.SECONDS))
            assertTrue(
                eventually(2_000) {
                    (viewModel.importPreview.value as? ImportPreviewState.Ready)
                        ?.model
                        ?.rows
                        ?.singleOrNull()
                        ?.entry
                        ?.user == "second@example.test"
                }
            )

            repository.releaseFirstPreview.countDown()
            assertTrue(repository.firstPreviewFinished.await(2, TimeUnit.SECONDS))
            executor.shutdown()
            assertTrue(executor.awaitTermination(2, TimeUnit.SECONDS))
            assertEquals(
                "second@example.test",
                ((viewModel.importPreview.value as ImportPreviewState.Ready)
                        .model
                        .rows
                        .single()
                        .entry)
                    ?.user,
            )
        } finally {
            dispatcher.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun `caret-prefixed query remains visible and uses normal prefix search`() {
        val viewModel =
            viewModel(
                initialEntries =
                    listOf(
                        Entry(id = "caret", user = "^500", pass = "caret-pass"),
                        Entry(id = "numeric", user = "500", pass = "numeric-pass"),
                    )
            )

        viewModel.setQuery("^500")

        assertEquals("^500", viewModel.query.value)
        assertEquals("^500", viewModel.page.value.query)
        assertEquals(listOf("caret"), viewModel.visibleEntries.map { it.id })
        assertNull(viewModel.page.value.openedId)
    }

    @Test
    fun `pinning keeps the entry in its current list position`() {
        val entries =
            listOf(
                Entry(id = "zeta", user = "zeta@example.test", pass = "zeta-pass"),
                Entry(id = "alpha", user = "alpha@example.test", pass = "alpha-pass"),
            )
        val viewModel = viewModel(initialEntries = entries)

        viewModel.togglePin("zeta")

        assertEquals(listOf("alpha", "zeta"), viewModel.visibleEntries.map { it.id })
        assertEquals(listOf("zeta"), viewModel.pinnedEntries.value.map { it.id })
    }

    @Test
    fun `paging retains every loaded row through an 800 account import`() {
        val entries =
            (1..800).map { index ->
                Entry(
                    id = "account-$index",
                    user = "%03d".format(index),
                    pass = "password-$index",
                )
            }
        val viewModel = viewModel(initialEntries = entries)

        repeat(20) { viewModel.loadNextPage() }

        assertEquals(800, viewModel.page.value.rows.size)
        assertEquals("001", viewModel.page.value.rows.first().user)
        assertEquals("800", viewModel.page.value.rows.last().user)
    }

    @Test
    fun `load next page keeps advancing while more rows remain`() {
        val entries =
            (1..75).map { index ->
                Entry(
                    id = "account-$index",
                    user = "%03d".format(index),
                    pass = "password-$index",
                )
            }
        val viewModel = viewModel(initialEntries = entries)

        repeat(3) { viewModel.loadNextPage() }

        assertEquals(75, viewModel.page.value.rows.size)
        assertEquals("001", viewModel.page.value.rows.first().user)
        assertEquals("075", viewModel.page.value.rows.last().user)
        assertTrue(viewModel.page.value.hasNext.not())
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
    fun `copying an entry keeps the currently loaded page in place`() {
        val entries =
            (1..75).map { index ->
                Entry(
                    id = "account-$index",
                    user = "%03d".format(index),
                    pass = "password-$index",
                )
            }
        val viewModel =
            EntryListViewModel(
                application = application,
                repository = PagedAccountRepository(entries),
                clipboard = FakeClipboard(),
                dispatcher = Dispatchers.Unconfined,
            )

        viewModel.loadNextPage()
        val loadedIds = viewModel.page.value.rows.map(Entry::id)

        viewModel.copyPass("account-75", application)

        assertEquals(loadedIds, viewModel.page.value.rows.map(Entry::id))
        assertNotNull(viewModel.page.value.rows.last().lastUsedAt)
        assertEquals(75, viewModel.page.value.rows.size)
    }

    @Test
    fun `copying a username uses the clipboard`() {
        val clipboard = FakeClipboard()
        val viewModel =
            viewModel(
                initialEntries =
                    listOf(
                        Entry(
                            id = "alpha",
                            user = "alpha@example.test",
                            pass = "alpha-pass",
                        )
                    ),
                clipboard = clipboard,
            )

        viewModel.copyUser("alpha", application)

        assertTrue(clipboard.wasUsed)
    }

    @Test
    fun `secure clipboard selects the platform sensitivity key for each API range`() {
        assertEquals(
            "android.content.extra.IS_SENSITIVE",
            sensitiveClipboardExtraKey(android.os.Build.VERSION_CODES.TIRAMISU - 1),
        )
        assertEquals(
            ClipDescription.EXTRA_IS_SENSITIVE,
            sensitiveClipboardExtraKey(android.os.Build.VERSION_CODES.TIRAMISU),
        )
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
    fun `deprecated direct import commits the validated preview snapshot`() {
        val imported = listOf(Entry(id = "imported", user = "imported@example.test", pass = "pass"))
        val store =
            FakeEntryPersistence(
                importedEntries = imported,
                rejectDirectImport = true,
            )
        val viewModel =
            viewModel(
                initialEntries =
                    listOf(Entry(id = "old", user = "old@example.test", pass = "pass")),
                store = store,
            )

        viewModel.importFrom(TestUri(), FileFormat.YAML, merge = false)

        assertEquals(imported, viewModel.entries.value)
        assertEquals(imported, store.savedEntries.last())
        assertEquals(1, store.previewImportCalls)
        assertEquals(0, store.directImportCalls)
    }

    @Test
    fun `prepare import exposes counts without mutating visible entries`() {
        val existing = Entry(id = "old", user = "old@example.test", pass = "pass")
        val imported =
            listOf(
                Entry(id = "new", user = "new@example.test", pass = "new-secret"),
                Entry(id = "duplicate", user = "NEW@example.test", pass = "duplicate-secret"),
            )
        val store = FakeEntryPersistence(importedEntries = imported)
        val viewModel = viewModel(initialEntries = listOf(existing), store = store)

        viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = true)

        val preview = viewModel.importPreview.value
        assertTrue(preview is ImportPreviewState.Ready)
        assertEquals(listOf(existing), viewModel.entries.value)
        assertTrue(store.savedEntries.isEmpty())
        assertFalse((preview as ImportPreviewState.Ready).summary.summary.contains("new-secret"))
        assertEquals(2, preview.summary.importCount)
        assertEquals(1, preview.summary.duplicateUserCount)
        assertEquals(3, preview.summary.resultCount)
    }

    @Test
    fun `cancel import clears preview without mutating visible entries`() {
        val existing = Entry(id = "old", user = "old@example.test", pass = "pass")
        val imported = listOf(Entry(id = "new", user = "new@example.test", pass = "pass"))
        val store = FakeEntryPersistence(importedEntries = imported)
        val viewModel = viewModel(initialEntries = listOf(existing), store = store)

        viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = false)
        viewModel.cancelImport()

        assertNull(viewModel.importPreview.value)
        assertEquals(listOf(existing), viewModel.entries.value)
        assertTrue(store.savedEntries.isEmpty())
    }

    @Test
    fun `confirm import replaces entries using retained preview`() {
        val existing = Entry(id = "old", user = "old@example.test", pass = "pass")
        val imported = listOf(Entry(id = "new", user = "new@example.test", pass = "pass"))
        val store = FakeEntryPersistence(importedEntries = imported)
        val viewModel = viewModel(initialEntries = listOf(existing), store = store)

        viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = false)
        viewModel.setReplaceConfirmed(true)
        viewModel.confirmImport()

        assertEquals(imported, viewModel.entries.value)
        assertEquals(imported, store.savedEntries.last())
        assertNull(viewModel.importPreview.value)
    }

    @Test
    fun `preview selection projects totals and imports only selected valid rows`() {
        val existing = Entry(id = "old", user = "old@example.test", pass = "old-pass")
        val first = Entry(id = "first", user = "shared@example.test", pass = "first-secret")
        val second = Entry(id = "second", user = "SHARED@example.test", pass = "second-secret")
        val preview =
            BackupImportPreview.fromRows(
                rows =
                    listOf(
                        BackupImportRow(rowNumber = 2, entry = first),
                        BackupImportRow(
                            rowNumber = 3,
                            entry = null,
                            issue =
                                com.copynote.app.data.BackupImportIssue(
                                    rowNumber = 3,
                                    column = "pass",
                                    reason =
                                        com.copynote.app.data.BackupImportValidationReason
                                            .BLANK_REQUIRED_FIELD,
                                ),
                        ),
                        BackupImportRow(rowNumber = 4, entry = second),
                    ),
                currentCount = 1,
            )
        val store = FakeEntryPersistence(importPreview = preview)
        val viewModel = viewModel(initialEntries = listOf(existing), store = store)

        viewModel.prepareImport(TestUri(), FileFormat.CSV, merge = true)
        val ready = viewModel.importPreview.value as ImportPreviewState.Ready
        assertEquals(2, ready.summary.importCount)
        assertEquals(1, ready.summary.invalidCount)
        assertEquals(3, ready.summary.resultCount)

        viewModel.toggleImportRow(2)
        val selected = viewModel.importPreview.value as ImportPreviewState.Ready
        assertEquals(1, selected.summary.importCount)
        assertEquals(0, selected.summary.duplicateUserCount)
        assertEquals(1, selected.summary.selectedCount)
        assertEquals(2, selected.summary.resultCount)
        assertEquals(1, selected.summary.invalidCount)
        viewModel.confirmImport()

        assertEquals(listOf(existing, second), store.savedEntries.last())
    }

    @Test
    fun `empty import selection leaves storage untouched`() {
        val imported = Entry(id = "new", user = "new@example.test", pass = "new-secret")
        val store =
            FakeEntryPersistence(
                importPreview = BackupImportPreview.fromEntries(listOf(imported), currentCount = 1)
            )
        val viewModel =
            viewModel(
                initialEntries =
                    listOf(Entry(id = "old", user = "old@example.test", pass = "old-pass")),
                store = store,
            )

        viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = false)
        viewModel.clearImportSelection()
        viewModel.confirmImport()

        assertTrue(store.savedEntries.isEmpty())
        assertTrue(viewModel.importPreview.value is ImportPreviewState.Ready)
    }

    @Test
    fun `replace import requires acknowledgement before mutating storage`() {
        val imported = Entry(id = "new", user = "new@example.test", pass = "new-secret")
        val store =
            FakeEntryPersistence(
                importPreview = BackupImportPreview.fromEntries(listOf(imported), currentCount = 1)
            )
        val viewModel = viewModel(store = store)

        viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = false)
        viewModel.confirmImport()
        assertTrue(store.savedEntries.isEmpty())

        viewModel.setReplaceConfirmed(true)
        viewModel.confirmImport()

        assertEquals(listOf(imported), store.savedEntries.last())
    }

    @Test
    fun `confirm import merges entries using retained preview`() {
        val existing = Entry(id = "old", user = "old@example.test", pass = "pass")
        val imported = listOf(Entry(id = "new", user = "new@example.test", pass = "pass"))
        val store = FakeEntryPersistence(importedEntries = imported)
        val viewModel = viewModel(initialEntries = listOf(existing), store = store)

        viewModel.prepareImport(TestUri(), FileFormat.CSV, merge = true)
        viewModel.confirmImport()

        assertEquals(listOf(existing, imported.single()), viewModel.entries.value)
        assertEquals(listOf(existing, imported.single()), store.savedEntries.last())
        assertNull(viewModel.importPreview.value)
    }

    @Test
    fun `invalid preview does not save or change visible entries`() {
        val existing = Entry(id = "old", user = "old@example.test", pass = "pass")
        val store =
            FakeEntryPersistence(
                importedEntries = listOf(Entry(id = "invalid", user = " ", pass = "secret"))
            )
        val viewModel = viewModel(initialEntries = listOf(existing), store = store)

        viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = false)

        assertTrue(viewModel.importPreview.value is ImportPreviewState.Error)
        assertEquals(listOf(existing), viewModel.entries.value)
        assertTrue(store.savedEntries.isEmpty())
    }

    @Test
    fun `persistence failure leaves entries intact after preview confirmation`() {
        val existing = Entry(id = "old", user = "old@example.test", pass = "pass")
        val imported = listOf(Entry(id = "new", user = "new@example.test", pass = "pass"))
        val store =
            FailingEntryPersistence(
                importedEntries = imported,
                saveFailure = storageFailure(StorageFailureReason.LOCAL_WRITE_FAILED),
            )
        val viewModel = viewModel(initialEntries = listOf(existing), store = store)

        viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = false)
        viewModel.setReplaceConfirmed(true)
        viewModel.confirmImport()

        assertEquals(listOf(existing), viewModel.entries.value)
        assertTrue(viewModel.message.value?.contains("could not be saved") == true)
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
    fun `local read failure explains how to recover from backup`() {
        val viewModel = failingLoadViewModel(StorageFailureReason.LOCAL_READ_FAILED)

        assertSafeNotice(
            "Saved entries could not be opened. Import a YAML or CSV backup.",
            viewModel.message.value,
        )
    }

    @Test
    fun `local write failure explains that entries were not saved`() {
        val viewModel =
            viewModel(
                initialEntries = listOf(Entry(user = "alice@example.test", pass = "secret")),
                store =
                    FailingEntryPersistence(
                        saveFailure = storageFailure(StorageFailureReason.LOCAL_WRITE_FAILED)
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

        viewModel.prepareImport(TestUri(), FileFormat.YAML, merge = false)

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
                debugLogMetadata =
                    DebugLogMetadata(
                        packageName = "com.copynote.app.debug",
                        versionName = "1.0.4-dev.3",
                        versionCode = 42,
                        buildType = "debug",
                        updateChannel = "development",
                        releasePageUrl = "https://github.com/example/copy-note/releases",
                        manufacturer = "Test Manufacturer",
                        model = "Test Model",
                        product = "test_product",
                        androidRelease = "15",
                        apiLevel = 35,
                        supportedAbis = listOf("x86_64", "arm64-v8a"),
                    ),
            )

        viewModel.addEntry("bob@example.test", "new secret")
        viewModel.exportDebugLog(TestUri())

        val debugLog = store.exportedDebugLog.orEmpty()
        assertTrue(debugLog.startsWith("Copy Note debug log\n"))
        assertTrue(debugLog.contains("package: com.copynote.app.debug"))
        assertTrue(debugLog.contains("version_name: 1.0.4-dev.3"))
        assertTrue(debugLog.contains("version_code: 42"))
        assertTrue(debugLog.contains("build_type: debug"))
        assertTrue(debugLog.contains("update_channel: development"))
        assertTrue(
            debugLog.contains("release_page_url: https://github.com/example/copy-note/releases")
        )
        assertTrue(debugLog.contains("device_manufacturer: Test Manufacturer"))
        assertTrue(debugLog.contains("device_model: Test Model"))
        assertTrue(debugLog.contains("device_product: test_product"))
        assertTrue(debugLog.contains("android_release: 15"))
        assertTrue(debugLog.contains("api_level: 35"))
        assertTrue(debugLog.contains("supported_abis: x86_64, arm64-v8a"))
        assertTrue(debugLog.contains("save requested"))
        assertTrue(debugLog.contains("save succeeded"))
        assertTrue(debugLog.contains("debug log export requested"))
        assertFalse(debugLog.contains("alice@example.test"))
        assertFalse(debugLog.contains("secret"))
    }

    @Test
    fun `debug log metadata is bounded and redacts manifest credentials`() {
        val longDeviceValue = "x".repeat(200)
        val metadata =
            DebugLogMetadata(
                packageName = "com.copynote.app",
                versionName = "1.0.4",
                versionCode = 1,
                buildType = "release",
                updateChannel = "stable",
                releasePageUrl =
                    "https://release-user:release-password@github.com/copy-note/releases" +
                        "?token=release-token",
                manufacturer = "Test\nManufacturer $longDeviceValue",
                model = longDeviceValue,
                product = "test_product",
                androidRelease = "15",
                apiLevel = 35,
                supportedAbis = listOf("x86_64"),
            )

        val debugLog = metadata.logLines().joinToString("\n")

        assertTrue(debugLog.contains("release_page_url: https://github.com/copy-note/releases"))
        assertFalse(debugLog.contains("release-user"))
        assertFalse(debugLog.contains("release-password"))
        assertFalse(debugLog.contains("release-token"))
        assertFalse(debugLog.contains("Test\nManufacturer"))
        assertFalse(debugLog.contains("x".repeat(81)))
    }

    @Test
    fun `debug log export includes safe storage failure details`() {
        val store =
            FailingEntryPersistence(
                saveFailure =
                    EntryStorageException(
                        operation = StorageOperation.SAVE,
                        reason = StorageFailureReason.LOCAL_WRITE_FAILED,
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
        assertTrue(debugLog.contains("LOCAL_WRITE_FAILED"))
        assertTrue(debugLog.contains("filesystem write failed"))
        assertFalse(debugLog.contains("alice@example.test"))
        assertFalse(debugLog.contains("secret"))
    }

    @Test
    fun `local read failure offers the import backup recovery action`() {
        val viewModel = failingLoadViewModel(StorageFailureReason.LOCAL_READ_FAILED)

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
    fun `local write failure does not offer a recovery action`() {
        val viewModel =
            viewModel(
                initialEntries = listOf(Entry(user = "alice@example.test", pass = "secret")),
                store =
                    FailingEntryPersistence(
                        saveFailure = storageFailure(StorageFailureReason.LOCAL_WRITE_FAILED)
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
            assertTrue(
                eventually(2_000) {
                    viewModel.entries.value == store.savedEntries.last()
                }
            )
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
                    StorageFailureReason.LOCAL_READ_FAILED -> StorageOperation.LOAD
                    StorageFailureReason.LOCAL_WRITE_FAILED -> StorageOperation.SAVE
                    StorageFailureReason.BACKUP_READ_FAILED -> StorageOperation.BACKUP_READ
                    StorageFailureReason.BACKUP_WRITE_FAILED -> StorageOperation.BACKUP_WRITE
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
        debugLogMetadata: DebugLogMetadata = DebugLogMetadata.current(),
    ): EntryListViewModel =
        EntryListViewModel(
            application = application,
            store = store,
            clipboard = clipboard,
            dispatcher = Dispatchers.Unconfined,
            initialEntries = initialEntries,
            debugLogMetadata = debugLogMetadata,
        )

    private class FakeEntryPersistence(
        private val importedEntries: List<Entry> = emptyList(),
        private val importPreview: BackupImportPreview? = null,
        private val rejectDirectImport: Boolean = false,
    ) : EntryPersistence {
        val savedEntries = mutableListOf<List<Entry>>()
        var exportedDebugLog: String? = null
        var directImportCalls = 0
            private set

        var previewImportCalls = 0
            private set

        override fun load(): List<Entry> = emptyList()

        override fun save(entries: List<Entry>) {
            savedEntries += entries
        }

        override fun importFrom(uri: Uri, format: FileFormat): List<Entry> = importedEntries.also {
            directImportCalls += 1
            if (rejectDirectImport) error("direct import must not be used")
        }

        override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview {
            previewImportCalls += 1
            return importPreview
                ?: BackupImportPreview.fromEntries(importedEntries, currentCount = 0)
        }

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

    private class PagedAccountRepository(initialEntries: List<Entry>) : AccountRepository {
        private var entries = initialEntries

        override fun page(query: String, offset: Int, limit: Int): AccountPage {
            val matching = entries.sortedBy(Entry::user)
            val rows = matching.drop(offset).take(limit)
            return AccountPage(
                entries = rows,
                totalMatches = matching.size,
                offset = offset,
                hasNext = offset + rows.size < matching.size,
            )
        }

        override fun pinned(limit: Int): List<Entry> = entries.filter { it.pinned }.take(limit)

        override fun openWindow(id: String, radius: Int): AccountWindow =
            AccountWindow(emptyList(), -1)

        override fun save(entry: Entry) {
            entries = entries.filterNot { it.id == entry.id } + entry
        }

        override fun delete(id: String) {
            entries = entries.filterNot { it.id == id }
        }

        override fun setPinned(id: String, pinned: Boolean) {
            entries = entries.map { if (it.id == id) it.copy(pinned = pinned) else it }
        }

        override fun markUsed(id: String, timestamp: Long) {
            entries = entries.map { if (it.id == id) it.copy(lastUsedAt = timestamp) else it }
        }

        override fun replaceAll(entries: Sequence<Entry>): Int {
            this.entries = entries.toList()
            return this.entries.size
        }

        override fun appendAll(entries: Sequence<Entry>): Int {
            val imported = entries.toList()
            this.entries += imported
            return imported.size
        }

        @Suppress("DEPRECATION")
        override fun importFrom(uri: Uri, format: FileFormat): Sequence<Entry> = emptySequence()

        override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview =
            BackupImportPreview.fromEntries(emptyList(), entries.size)

        override fun export(format: FileFormat, sink: Appendable) = Unit

        override fun exportTo(uri: Uri, format: FileFormat) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit
    }

    private class PageDuringSaveRepository(private val initialEntry: Entry) : AccountRepository {
        private var entries = listOf(initialEntry)
        private val pageCalls = AtomicInteger()
        val saveStarted = CountDownLatch(1)
        val releaseSave = CountDownLatch(1)
        val saveFinished = CountDownLatch(1)
        val pageStartedDuringSave = CountDownLatch(1)
        val releasePage = CountDownLatch(1)
        val refreshPageStarted = CountDownLatch(1)
        val pageCallCount: Int
            get() = pageCalls.get()

        override fun page(query: String, offset: Int, limit: Int): AccountPage {
            val call = pageCalls.getAndIncrement()
            if (call == 0) return AccountPage(listOf(initialEntry), 1, offset, hasNext = false)

            val snapshot = synchronized(this) { entries.toList() }
            if (call == 1) {
                pageStartedDuringSave.countDown()
                releasePage.await(2, TimeUnit.SECONDS)
            } else {
                refreshPageStarted.countDown()
            }
            return AccountPage(snapshot, snapshot.size, offset, hasNext = false)
        }

        override fun pinned(limit: Int): List<Entry> = emptyList()

        override fun openWindow(id: String, radius: Int): AccountWindow =
            AccountWindow(emptyList(), -1)

        override fun save(entry: Entry) {
            saveStarted.countDown()
            releaseSave.await(2, TimeUnit.SECONDS)
            synchronized(this) {
                entries = listOf(initialEntry, entry)
            }
            saveFinished.countDown()
        }

        override fun delete(id: String) = Unit

        override fun setPinned(id: String, pinned: Boolean) = Unit

        override fun markUsed(id: String, timestamp: Long) = Unit

        override fun replaceAll(entries: Sequence<Entry>): Int = entries.count()

        override fun appendAll(entries: Sequence<Entry>): Int = entries.count()

        @Deprecated("Use previewImport followed by replaceAll or appendAll")
        override fun importFrom(uri: Uri, format: FileFormat): Sequence<Entry> = emptySequence()

        override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview =
            BackupImportPreview.fromEntries(emptyList(), currentCount = 0)

        override fun export(format: FileFormat, sink: Appendable) = Unit

        override fun exportTo(uri: Uri, format: FileFormat) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit
    }

    private class PageDuringReplaceRepository(
        private val initialEntry: Entry,
        private val importedEntry: Entry,
    ) : AccountRepository {
        private var entries = listOf(initialEntry)
        private val pageCalls = AtomicInteger()
        val replaceStarted = CountDownLatch(1)
        val releaseReplace = CountDownLatch(1)
        val replaceFinished = CountDownLatch(1)
        val pageStartedDuringImport = CountDownLatch(1)
        val releasePage = CountDownLatch(1)
        val refreshPageStarted = CountDownLatch(1)

        override fun page(query: String, offset: Int, limit: Int): AccountPage {
            val call = pageCalls.getAndIncrement()
            if (call == 0) return AccountPage(listOf(initialEntry), 1, offset, hasNext = false)

            val snapshot = synchronized(this) { entries.toList() }
            if (call == 1) {
                pageStartedDuringImport.countDown()
                releasePage.await(2, TimeUnit.SECONDS)
            } else {
                refreshPageStarted.countDown()
            }
            return AccountPage(snapshot, snapshot.size, offset, hasNext = false)
        }

        override fun pinned(limit: Int): List<Entry> = emptyList()

        override fun openWindow(id: String, radius: Int): AccountWindow =
            AccountWindow(emptyList(), -1)

        override fun save(entry: Entry) = Unit

        override fun delete(id: String) = Unit

        override fun setPinned(id: String, pinned: Boolean) = Unit

        override fun markUsed(id: String, timestamp: Long) = Unit

        override fun replaceAll(entries: Sequence<Entry>): Int {
            val replacement = entries.toList()
            replaceStarted.countDown()
            releaseReplace.await(2, TimeUnit.SECONDS)
            synchronized(this) {
                this.entries = replacement
            }
            replaceFinished.countDown()
            return replacement.size
        }

        override fun appendAll(entries: Sequence<Entry>): Int = entries.count()

        @Deprecated("Use previewImport followed by replaceAll or appendAll")
        override fun importFrom(uri: Uri, format: FileFormat): Sequence<Entry> = emptySequence()

        override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview =
            BackupImportPreview.fromEntries(listOf(importedEntry), currentCount = 1)

        override fun export(format: FileFormat, sink: Appendable) = Unit

        override fun exportTo(uri: Uri, format: FileFormat) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit
    }

    private class DeferredPageRepository(private val initialEntry: Entry) : AccountRepository {
        private var entries = listOf(initialEntry)
        private val pageCalls = AtomicInteger()
        val firstPageStarted = CountDownLatch(1)
        val releaseFirstPage = CountDownLatch(1)
        val firstPageReturned = CountDownLatch(1)
        val saveFinished = CountDownLatch(1)

        override fun page(query: String, offset: Int, limit: Int): AccountPage {
            if (pageCalls.getAndIncrement() == 0) {
                firstPageStarted.countDown()
                releaseFirstPage.await(2, TimeUnit.SECONDS)
                firstPageReturned.countDown()
                return AccountPage(
                    entries = listOf(initialEntry),
                    totalMatches = 1,
                    offset = 0,
                    hasNext = false,
                )
            }
            val pageEntries = entries.drop(offset).take(limit)
            return AccountPage(
                entries = pageEntries,
                totalMatches = entries.size,
                offset = offset,
                hasNext = offset + pageEntries.size < entries.size,
            )
        }

        override fun pinned(limit: Int): List<Entry> = entries.filter { it.pinned }.take(limit)

        override fun openWindow(id: String, radius: Int): AccountWindow =
            AccountWindow(entries, entries.indexOfFirst { it.id == id })

        override fun save(entry: Entry) {
            entries = entries.filterNot { it.id == entry.id } + entry
            saveFinished.countDown()
        }

        override fun delete(id: String) {
            entries = entries.filterNot { it.id == id }
        }

        override fun setPinned(id: String, pinned: Boolean) {
            entries = entries.map { if (it.id == id) it.copy(pinned = pinned) else it }
        }

        override fun markUsed(id: String, timestamp: Long) {
            entries = entries.map { if (it.id == id) it.copy(lastUsedAt = timestamp) else it }
        }

        override fun replaceAll(entries: Sequence<Entry>): Int {
            this.entries = entries.toList()
            return this.entries.size
        }

        override fun appendAll(entries: Sequence<Entry>): Int {
            val imported = entries.toList()
            this.entries += imported
            return imported.size
        }

        @Suppress("DEPRECATION")
        override fun importFrom(uri: Uri, format: FileFormat): Sequence<Entry> = emptySequence()

        override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview =
            BackupImportPreview.fromEntries(emptyList(), entries.size)

        override fun export(format: FileFormat, sink: Appendable) = Unit

        override fun exportTo(uri: Uri, format: FileFormat) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit
    }

    private class DeferredContinuationRepository(
        private val initial: Entry,
        private val stale: Entry,
        private val fresh: Entry,
    ) : AccountRepository {
        val initialPageFinished = CountDownLatch(1)
        val continuationStarted = CountDownLatch(1)
        val releaseContinuation = CountDownLatch(1)
        val continuationFinished = CountDownLatch(1)

        override fun page(query: String, offset: Int, limit: Int): AccountPage =
            when {
                query.isEmpty() && offset == 0 -> {
                    initialPageFinished.countDown()
                    AccountPage(
                        entries = listOf(initial),
                        totalMatches = 2,
                        offset = 0,
                        hasNext = true,
                    )
                }
                query.isEmpty() && offset == 1 -> {
                    continuationStarted.countDown()
                    releaseContinuation.await(2, TimeUnit.SECONDS)
                    continuationFinished.countDown()
                    AccountPage(
                        entries = listOf(stale),
                        totalMatches = 2,
                        offset = 1,
                        hasNext = false,
                    )
                }
                query == "needle" ->
                    AccountPage(
                        entries = listOf(fresh),
                        totalMatches = 1,
                        offset = 0,
                        hasNext = false,
                    )
                else -> error("unexpected page request: query=$query offset=$offset limit=$limit")
            }

        override fun pinned(limit: Int): List<Entry> = emptyList()

        override fun openWindow(id: String, radius: Int): AccountWindow =
            AccountWindow(emptyList(), -1)

        override fun save(entry: Entry) = Unit

        override fun delete(id: String) = Unit

        override fun setPinned(id: String, pinned: Boolean) = Unit

        override fun markUsed(id: String, timestamp: Long) = Unit

        override fun replaceAll(entries: Sequence<Entry>): Int = entries.count()

        override fun appendAll(entries: Sequence<Entry>): Int = entries.count()

        @Suppress("DEPRECATION")
        override fun importFrom(uri: Uri, format: FileFormat): Sequence<Entry> = emptySequence()

        override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview =
            BackupImportPreview.fromEntries(emptyList(), 0)

        override fun export(format: FileFormat, sink: Appendable) = Unit

        override fun exportTo(uri: Uri, format: FileFormat) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit
    }

    private class DeferredQuickAccessRepository(
        private val entries: MutableList<Entry>,
        private val targetId: String,
        private val refreshId: String,
    ) :
        AccountRepository {
        val firstPageFinished = CountDownLatch(1)
        val secondPageStarted = CountDownLatch(1)
        val releaseSecondPage = CountDownLatch(1)
        val secondPageFinished = CountDownLatch(1)
        val targetLookupStarted = CountDownLatch(1)
        val releaseTargetLookup = CountDownLatch(1)
        val targetLookupFinished = CountDownLatch(1)
        val refreshStarted = CountDownLatch(1)
        val releaseMutationRefresh = CountDownLatch(1)
        val mutationRefreshFinished = CountDownLatch(1)
        @Volatile private var mainWindowLoaded = false
        @Volatile private var targetLookupPending = true
        @Volatile private var mutationRefreshPending = false

        override fun page(query: String, offset: Int, limit: Int): AccountPage =
            when {
                query.isEmpty() && offset == 0 && !mainWindowLoaded -> {
                    firstPageFinished.countDown()
                    AccountPage(
                        entries.sortedBy(Entry::user).take(limit),
                        entries.size,
                        0,
                        entries.size > limit,
                    )
                }
                query.isEmpty() && offset == limit && !mainWindowLoaded -> {
                    secondPageStarted.countDown()
                    releaseSecondPage.await(2, TimeUnit.SECONDS)
                    mainWindowLoaded = true
                    secondPageFinished.countDown()
                    AccountPage(
                        entries = entries.sortedBy(Entry::user).drop(offset).take(limit),
                        totalMatches = entries.size,
                        offset = offset,
                        hasNext = offset + limit < entries.size,
                    )
                }
                query.isEmpty() && mainWindowLoaded && offset == 0 && targetLookupPending -> {
                    targetLookupStarted.countDown()
                    targetLookupPending = false
                    releaseTargetLookup.await(2, TimeUnit.SECONDS)
                    targetLookupFinished.countDown()
                    AccountPage(
                        entries = entries.sortedBy(Entry::user).drop(offset).take(limit),
                        totalMatches = entries.size,
                        offset = offset,
                        hasNext = offset + limit < entries.size,
                    )
                }
                query.isEmpty() && mainWindowLoaded && offset == 0 && mutationRefreshPending -> {
                    refreshStarted.countDown()
                    releaseMutationRefresh.await(2, TimeUnit.SECONDS)
                    mutationRefreshPending = false
                    mutationRefreshFinished.countDown()
                    AccountPage(
                        entries = entries.sortedBy(Entry::user).take(limit),
                        totalMatches = entries.size,
                        offset = 0,
                        hasNext = entries.size > limit,
                    )
                }
                else -> error("unexpected page request: query=$query offset=$offset limit=$limit")
            }

        override fun pinned(limit: Int): List<Entry> = entries.filter { it.pinned }.take(limit)

        override fun openWindow(id: String, radius: Int): AccountWindow =
            AccountWindow(emptyList(), -1)

        override fun save(entry: Entry) = Unit

        override fun delete(id: String) = Unit

        override fun setPinned(id: String, pinned: Boolean) {
            val index = entries.indexOfFirst { it.id == id }
            if (index >= 0) {
                entries[index] = entries[index].copy(pinned = pinned)
                if (id == refreshId) mutationRefreshPending = true
            }
        }

        override fun markUsed(id: String, timestamp: Long) = Unit

        override fun replaceAll(entries: Sequence<Entry>): Int = entries.count()

        override fun appendAll(entries: Sequence<Entry>): Int = entries.count()

        @Suppress("DEPRECATION")
        override fun importFrom(uri: Uri, format: FileFormat): Sequence<Entry> = emptySequence()

        override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview =
            BackupImportPreview.fromEntries(emptyList(), 0)

        override fun export(format: FileFormat, sink: Appendable) = Unit

        override fun exportTo(uri: Uri, format: FileFormat) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit
    }

    private class DeferredImportRepository : AccountRepository {
        val firstPreviewStarted = CountDownLatch(1)
        val releaseFirstPreview = CountDownLatch(1)
        val firstPreviewFinished = CountDownLatch(1)
        val secondPreviewStarted = CountDownLatch(1)
        val releaseSecondPreview = CountDownLatch(1)
        val secondPreviewFinished = CountDownLatch(1)
        private val previewCalls = AtomicInteger()

        override fun page(query: String, offset: Int, limit: Int): AccountPage =
            AccountPage(emptyList(), 0, offset, hasNext = false)

        override fun pinned(limit: Int): List<Entry> = emptyList()

        override fun openWindow(id: String, radius: Int): AccountWindow =
            AccountWindow(emptyList(), -1)

        override fun save(entry: Entry) = Unit

        override fun delete(id: String) = Unit

        override fun setPinned(id: String, pinned: Boolean) = Unit

        override fun markUsed(id: String, timestamp: Long) = Unit

        override fun replaceAll(entries: Sequence<Entry>): Int = entries.count()

        override fun appendAll(entries: Sequence<Entry>): Int = entries.count()

        @Suppress("DEPRECATION")
        override fun importFrom(uri: Uri, format: FileFormat): Sequence<Entry> = emptySequence()

        override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview {
            val call = previewCalls.incrementAndGet()
            val (started, release, finished, user) =
                if (call == 1) {
                    Quadruple(
                        firstPreviewStarted,
                        releaseFirstPreview,
                        firstPreviewFinished,
                        "first@example.test",
                    )
                } else {
                    Quadruple(
                        secondPreviewStarted,
                        releaseSecondPreview,
                        secondPreviewFinished,
                        "second@example.test",
                    )
                }
            started.countDown()
            release.await(2, TimeUnit.SECONDS)
            finished.countDown()
            return BackupImportPreview.fromEntries(
                listOf(Entry(id = user, user = user, pass = "secret")),
                currentCount = 0,
            )
        }

        override fun export(format: FileFormat, sink: Appendable) = Unit

        override fun exportTo(uri: Uri, format: FileFormat) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit

        private data class Quadruple(
            val started: CountDownLatch,
            val release: CountDownLatch,
            val finished: CountDownLatch,
            val user: String,
        )
    }

    private fun eventually(timeoutMillis: Long, predicate: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        while (System.nanoTime() < deadline) {
            if (predicate()) return true
            Thread.yield()
        }
        return predicate()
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

        override fun previewImport(
            uri: Uri,
            format: FileFormat,
        ): BackupImportPreview = BackupImportPreview.fromEntries(emptyList(), 0)

        override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit
    }

    private class FailingEntryPersistence(
        private val loadFailure: EntryStorageException? = null,
        private val saveFailure: Exception? =
            IllegalStateException("secret should not reach the UI"),
        private val importFailure: EntryStorageException? = null,
        private val exportFailure: EntryStorageException? = null,
        private val importedEntries: List<Entry> = emptyList(),
    ) : EntryPersistence {
        val savedEntries = mutableListOf<List<Entry>>()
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
            return importedEntries
        }

        override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview {
            importFailure?.let { throw it }
            return BackupImportPreview.fromEntries(importedEntries, currentCount = 0)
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

        override fun previewImport(
            uri: Uri,
            format: FileFormat,
        ): BackupImportPreview = BackupImportPreview.fromEntries(emptyList(), 0)

        override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit
    }
}
