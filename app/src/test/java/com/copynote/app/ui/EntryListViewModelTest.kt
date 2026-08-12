package com.copynote.app.ui

import android.app.Application
import android.content.Context
import android.net.TestUri
import android.net.Uri
import com.copynote.app.data.EntryPersistence
import com.copynote.app.data.FileFormat
import com.copynote.app.model.Entry
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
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
    fun `android view model factory can construct the view model from an application`() {
        val constructor =
            EntryListViewModel::class.java.constructors.singleOrNull { candidate ->
                candidate.parameterTypes.contentEquals(arrayOf(Application::class.java))
            }

        assertNotNull(constructor)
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

        override fun load(): List<Entry> = emptyList()

        override fun save(entries: List<Entry>) {
            savedEntries += entries
        }

        override fun importFrom(uri: Uri, format: FileFormat): List<Entry> = importedEntries

        override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) = Unit
    }

    private class FakeClipboard : ClipboardGateway {
        var wasUsed = false

        override fun copy(context: Context, label: String, text: String) {
            wasUsed = true
        }
    }

    private class FailingEntryPersistence : EntryPersistence {
        override fun load(): List<Entry> = emptyList()

        override fun save(entries: List<Entry>) {
            throw IllegalStateException("secret should not reach the UI")
        }

        override fun importFrom(uri: Uri, format: FileFormat): List<Entry> = emptyList()

        override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) {
            throw IllegalStateException("secret should not reach the UI")
        }
    }

    private class FailingLoadEntryPersistence : EntryPersistence {
        override fun load(): List<Entry> {
            throw IllegalStateException("secret should not reach the UI")
        }

        override fun save(entries: List<Entry>) = Unit

        override fun importFrom(uri: Uri, format: FileFormat): List<Entry> = emptyList()

        override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) = Unit
    }
}
