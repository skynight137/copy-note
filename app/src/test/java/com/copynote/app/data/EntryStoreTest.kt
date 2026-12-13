package com.copynote.app.data

import android.app.Application
import android.net.TestUri
import android.net.Uri
import com.copynote.app.model.Entry
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("DEPRECATION")
class EntryStoreTest {

    private val application = Application()

    @Test
    fun `load reads entries from app private storage`() {
        val entries = listOf(Entry(user = "alice@example.test", pass = "secret"))
        val localStore = FakeLocalTextStore(YamlCodec.encode(entries))

        val loaded = entryStore(localStore).load()

        assertSamePersistedFields(entries, loaded)
    }

    @Test
    fun `load returns an empty list when app data does not exist`() {
        assertTrue(entryStore(FakeLocalTextStore()).load().isEmpty())
    }

    @Test
    fun `save writes entries as plaintext YAML app data`() {
        val entries = listOf(Entry(user = "alice@example.test", pass = "secret"))
        val localStore = FakeLocalTextStore()

        entryStore(localStore).save(entries)

        assertEquals(YamlCodec.encode(entries), localStore.text)
    }

    @Test
    fun `local read failure is classified as a load failure`() {
        val exception =
            kotlin
                .runCatching {
                    entryStore(FakeLocalTextStore(failReads = true)).load()
                }
                .exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        exception as EntryStorageException
        assertEquals(StorageOperation.LOAD, exception.operation)
        assertEquals(StorageFailureReason.LOCAL_READ_FAILED, exception.reason)
        assertEquals("Local storage operation failed", exception.message)
    }

    @Test
    fun `local write failure is classified as a save failure`() {
        val exception =
            kotlin
                .runCatching {
                    entryStore(FakeLocalTextStore(failWrites = true)).save(emptyList())
                }
                .exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        exception as EntryStorageException
        assertEquals(StorageOperation.SAVE, exception.operation)
        assertEquals(StorageFailureReason.LOCAL_WRITE_FAILED, exception.reason)
        assertEquals("Local storage operation failed", exception.message)
    }

    @Test
    fun `default store persists in the application files directory`() {
        val directory = Files.createTempDirectory("copy-note-entry-store-default-test").toFile()
        directory.deleteOnExit()
        val entries = listOf(Entry(user = "alice@example.test", pass = "secret"))

        EntryStore(TestApplication(directory)).save(entries)

        assertEquals(YamlCodec.encode(entries), File(directory, "entries.yml").readText())
        assertSamePersistedFields(entries, EntryStore(TestApplication(directory)).load())
    }

    @Test
    fun `backup import reports read failure when document stream is missing`() {
        val exception =
            kotlin
                .runCatching {
                    entryStore(FakeLocalTextStore(), FakeDocumentStore())
                        .previewImport(TestUri(), FileFormat.YAML)
                }
                .exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        exception as EntryStorageException
        assertEquals(StorageOperation.BACKUP_READ, exception.operation)
        assertEquals(StorageFailureReason.BACKUP_READ_FAILED, exception.reason)
    }

    @Test
    fun `backup export reports write failure when document stream is missing`() {
        val exception =
            kotlin
                .runCatching {
                    entryStore(FakeLocalTextStore(), NullOutputDocumentStore())
                        .exportTo(
                            TestUri(),
                            FileFormat.YAML,
                            emptyList(),
                        )
                }
                .exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        exception as EntryStorageException
        assertEquals(StorageOperation.BACKUP_WRITE, exception.operation)
        assertEquals(StorageFailureReason.BACKUP_WRITE_FAILED, exception.reason)
    }

    @Test
    fun `yaml import and export remain plaintext backup operations`() {
        val entries =
            listOf(
                Entry(
                    user = "alice@example.test",
                    pass = "secret,with,commas",
                    pinned = true,
                    lastUsedAt = 1_725_000_000_123,
                )
            )
        val documentStore = FakeDocumentStore()
        val store = entryStore(FakeLocalTextStore(), documentStore)
        val uri = TestUri()
        documentStore.documents[uri.toString()] = YamlCodec.encode(entries)

        val imported = store.previewImport(uri, FileFormat.YAML).entries
        store.exportTo(uri, FileFormat.YAML, imported)

        val exported = documentStore.documents[uri.toString()]!!
        assertSamePersistedFields(entries, YamlCodec.decode(exported))
        assertTrue(exported.startsWith("- user:"))
    }

    @Test
    fun `csv import and export remain plaintext backup operations`() {
        val entries =
            listOf(
                Entry(
                    user = "alice@example.test",
                    pass = "secret\nwith newline",
                    pinned = true,
                    lastUsedAt = 1_725_000_000_123,
                )
            )
        val documentStore = FakeDocumentStore()
        val store = entryStore(FakeLocalTextStore(), documentStore)
        val uri = TestUri()
        documentStore.documents[uri.toString()] = CsvCodec.encode(entries)

        val imported = store.previewImport(uri, FileFormat.CSV).entries
        store.exportTo(uri, FileFormat.CSV, imported)

        val exported = documentStore.documents[uri.toString()]!!
        assertSamePersistedFields(entries, CsvCodec.decode(exported))
        assertTrue(exported.startsWith("user,pass,"))
    }

    private fun entryStore(
        localStore: LocalTextStore,
        documentStore: DocumentStore = FakeDocumentStore(),
    ): EntryStore = EntryStore(localStore, documentStore)

    private fun assertSamePersistedFields(expected: List<Entry>, actual: List<Entry>) {
        assertEquals(
            expected.map { listOf(it.user, it.pass, it.pinned, it.lastUsedAt) },
            actual.map { listOf(it.user, it.pass, it.pinned, it.lastUsedAt) },
        )
    }

    private class TestApplication(private val directory: File) : Application() {
        override fun getFilesDir(): File = directory
    }

    private class FakeLocalTextStore(
        initialText: String? = null,
        private val failReads: Boolean = false,
        private val failWrites: Boolean = false,
    ) : LocalTextStore {
        var text: String? = initialText

        override fun readText(): String? {
            if (failReads) {
                throw EntryStorageException(
                    operation = StorageOperation.LOAD,
                    reason = StorageFailureReason.LOCAL_READ_FAILED,
                )
            }
            return text
        }

        override fun writeText(value: String) {
            if (failWrites) {
                throw EntryStorageException(
                    operation = StorageOperation.SAVE,
                    reason = StorageFailureReason.LOCAL_WRITE_FAILED,
                )
            }
            text = value
        }
    }

    private class FakeDocumentStore : DocumentStore {
        val documents = mutableMapOf<String, String>()

        override fun read(uri: Uri): String? = documents[uri.toString()]

        override fun write(uri: Uri, text: String) {
            documents[uri.toString()] = text
        }
    }

    private class NullOutputDocumentStore : DocumentStore {
        override fun read(uri: Uri): String? = ""

        override fun write(uri: Uri, text: String) {
            val stream: java.io.OutputStream? = null
            stream?.bufferedWriter()?.use { it.write(text) }
            if (stream == null) {
                throw IllegalStateException("openOutputStream returned null")
            }
        }
    }
}
