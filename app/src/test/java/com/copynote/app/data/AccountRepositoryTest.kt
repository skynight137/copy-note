package com.copynote.app.data

import android.net.TestUri
import android.net.Uri
import com.copynote.app.model.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("DEPRECATION")
class AccountRepositoryTest {

    @Test
    fun `page searches by account prefix and reports bounded continuation`() {
        val repository =
            repositoryWith(
                Entry(id = "account-5000", user = "5000", pass = "a"),
                Entry(id = "account-5010", user = "5010", pass = "b"),
                Entry(id = "other", user = "other", pass = "c"),
            )

        assertEquals(
            listOf("5000", "5010"),
            repository.page(query = "50", offset = 0, limit = 50).entries.map { it.user },
        )
        assertTrue(repository.page(query = "50", offset = 0, limit = 1).hasNext)
    }

    @Test
    fun `open window returns target and nearby rows in stable username order`() {
        val repository =
            repositoryWith(
                Entry(id = "account-5000", user = "5000", pass = "a"),
                Entry(id = "account-5010", user = "5010", pass = "b", pinned = true),
                Entry(id = "account-5020", user = "5020", pass = "c"),
            )

        val window = repository.openWindow(id = "account-5010", radius = 1)

        assertEquals("5010", window.entries[window.targetIndex].user)
        assertEquals(listOf("5000", "5010", "5020"), window.entries.map { it.user })
    }

    @Test
    fun `pinning does not change the main list position`() {
        val repository =
            repositoryWith(
                Entry(id = "zeta", user = "zeta", pass = "z"),
                Entry(id = "alpha", user = "alpha", pass = "a"),
            )

        repository.setPinned("zeta", true)

        assertEquals(
            listOf("alpha", "zeta"),
            repository.page("", 0, 50).entries.map { it.user },
        )
        assertEquals(listOf("zeta"), repository.pinned(50).map { it.user })
    }

    @Test
    fun `pin and last used mutations preserve every entry field`() {
        val original =
            Entry(
                id = "account",
                user = "Account",
                pass = "secret",
                pinned = false,
                lastUsedAt = null,
            )
        val repository = repositoryWith(original)

        repository.setPinned(original.id, true)
        repository.markUsed(original.id, 42)

        assertEquals(
            original.copy(pinned = true, lastUsedAt = 42),
            repository.page("", 0, 50).entries.single(),
        )
    }

    @Test
    fun `legacy repository rejects data beyond its fallback growth boundary`() {
        val repository =
            LegacyAccountRepository(
                store =
                    object : EntryPersistence {
                        override fun load(): List<Entry> = emptyList()

                        override fun save(entries: List<Entry>) = Unit

                        override fun importFrom(uri: Uri, format: FileFormat): List<Entry> =
                            emptyList()

                        override fun previewImport(
                            uri: Uri,
                            format: FileFormat,
                        ): BackupImportPreview = BackupImportPreview.fromEntries(emptyList(), 0)

                        override fun exportTo(
                            uri: Uri,
                            format: FileFormat,
                            entries: List<Entry>,
                        ) = Unit

                        override fun exportDebugLog(uri: Uri, log: String) = Unit
                    },
                initialEntries =
                    List(10_001) { index ->
                        Entry(id = "entry-$index", user = "user-$index", pass = "secret")
                    },
            )

        val error = runCatching { repository.page("", 0, 50) }.exceptionOrNull()

        assertTrue(error is EntryStorageException)
        assertEquals(
            StorageFailureReason.LOCAL_READ_FAILED,
            (error as EntryStorageException).reason,
        )
    }

    @Test
    fun `import preview validates once and reports current and merged counts`() {
        val imported =
            listOf(
                Entry(user = "new@example.test", pass = "new-secret"),
                Entry(user = "NEW@example.test", pass = "duplicate-secret"),
            )
        val repository =
            LegacyAccountRepository(
                store =
                    object : EntryPersistence {
                        override fun load(): List<Entry> =
                            listOf(Entry(user = "existing", pass = "old"))

                        override fun save(entries: List<Entry>) = Unit

                        override fun importFrom(uri: Uri, format: FileFormat): List<Entry> =
                            error("preview must not use direct import")

                        override fun previewImport(
                            uri: Uri,
                            format: FileFormat,
                        ): BackupImportPreview =
                            BackupImportPreview.fromEntries(imported, currentCount = 0)

                        override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) =
                            Unit

                        override fun exportDebugLog(uri: Uri, log: String) = Unit
                    }
            )

        val preview = repository.previewImport(TestUri(), FileFormat.YAML)

        assertEquals(2, preview.importCount)
        assertEquals(1, preview.duplicateUserCount)
        assertEquals(1, preview.currentCount)
        assertEquals(3, preview.mergeResultCount)
    }

    private fun repositoryWith(vararg entries: Entry): AccountRepository =
        LegacyAccountRepository(
            store =
                object : EntryPersistence {
                    private var saved = entries.toList()

                    override fun load(): List<Entry> = saved

                    override fun save(entries: List<Entry>) {
                        saved = entries
                    }

                    override fun importFrom(uri: Uri, format: FileFormat): List<Entry> = emptyList()

                    override fun previewImport(
                        uri: Uri,
                        format: FileFormat,
                    ): BackupImportPreview = BackupImportPreview.fromEntries(emptyList(), 0)

                    override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) = Unit

                    override fun exportDebugLog(uri: Uri, log: String) = Unit
                },
            initialEntries = entries.toList(),
        )
}
