package com.copynote.app.data

import android.app.Application
import android.net.TestUri
import android.net.Uri
import com.copynote.app.model.Entry
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryStoreTest {

    private val application = Application()

    @Test
    fun `load reads entries from encrypted storage`() {
        val entries = listOf(Entry(user = "alice@example.test", pass = "secret"))
        val encryptedStore = FakeEncryptedTextStore(YamlCodec.encode(entries))
        val legacyFile = temporaryLegacyFile()

        val loaded = entryStore(legacyFile, encryptedStore).load()

        assertSamePersistedFields(entries, loaded)
        assertFalse(legacyFile.exists())
    }

    @Test
    fun `load removes a legacy file left beside readable encrypted data`() {
        val entries = listOf(Entry(user = "alice@example.test", pass = "secret"))
        val legacyFile = temporaryLegacyFile(YamlCodec.encode(entries))
        val encryptedStore = FakeEncryptedTextStore(YamlCodec.encode(entries))

        val loaded = entryStore(legacyFile, encryptedStore).load()

        assertSamePersistedFields(entries, loaded)
        assertFalse(legacyFile.exists())
    }

    @Test
    fun `load fails when legacy cleanup cannot complete`() {
        val entries = listOf(Entry(user = "alice@example.test", pass = "secret"))
        val backingFile = temporaryLegacyFile(YamlCodec.encode(entries))
        val legacyFile = UndeletableFile(backingFile.path)
        val encryptedStore = FakeEncryptedTextStore(YamlCodec.encode(entries))

        val exception =
            kotlin
                .runCatching {
                    entryStore(legacyFile, encryptedStore).load()
                }
                .exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        exception as EntryStorageException
        assertEquals(StorageOperation.LOAD, exception.operation)
        assertEquals(StorageFailureReason.LEGACY_DELETE_FAILED, exception.reason)
        assertTrue(legacyFile.exists())
    }

    @Test
    fun `load migrates legacy plaintext and removes it after encrypted replacement is readable`() {
        val entries = listOf(Entry(user = "alice@example.test", pass = "secret"))
        val legacyFile = temporaryLegacyFile(YamlCodec.encode(entries))
        val encryptedStore = FakeEncryptedTextStore()

        val loaded = entryStore(legacyFile, encryptedStore).load()

        assertSamePersistedFields(entries, loaded)
        assertEquals(YamlCodec.encode(entries), encryptedStore.text)
        assertFalse(legacyFile.exists())
    }

    fun `failed encrypted migration preserves legacy plaintext`() {
        val entries = listOf(Entry(user = "alice@example.test", pass = "secret"))
        val legacyFile = temporaryLegacyFile(YamlCodec.encode(entries))
        val encryptedStore = FakeEncryptedTextStore(failWrites = true)

        val exception =
            kotlin
                .runCatching {
                    entryStore(legacyFile, encryptedStore).load()
                }
                .exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        exception as EntryStorageException
        assertEquals(StorageOperation.MIGRATE, exception.operation)
        assertEquals(StorageFailureReason.LEGACY_MIGRATION_FAILED, exception.reason)
        assertTrue(legacyFile.exists())
        assertEquals(YamlCodec.encode(entries), legacyFile.readText())
        assertEquals("Local storage operation failed", exception.message)
    }

    @Test
    fun `failed plaintext migration reports legacy migration failed and preserves plaintext`() {
        val entries = listOf(Entry(user = "alice@example.test", pass = "secret"))
        val legacyFile = temporaryLegacyFile(YamlCodec.encode(entries))
        val encryptedStore = FakeEncryptedTextStore(failWrites = true)

        val exception =
            kotlin
                .runCatching {
                    entryStore(legacyFile, encryptedStore).load()
                }
                .exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        exception as EntryStorageException
        assertEquals(StorageOperation.MIGRATE, exception.operation)
        assertEquals(StorageFailureReason.LEGACY_MIGRATION_FAILED, exception.reason)
        assertTrue(legacyFile.exists())
        assertEquals(YamlCodec.encode(entries), legacyFile.readText())
        assertEquals("Local storage operation failed", exception.message)
        assertFalse(exception.toString().contains("alice@example.test"))
        assertFalse(exception.toString().contains("secret"))
    }

    @Test
    fun `backup import reports read failure when document stream is missing`() {
        val exception =
            kotlin
                .runCatching {
                    entryStore(FakeDocumentStore()).importFrom(TestUri(), FileFormat.YAML)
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
                    entryStore(NullOutputDocumentStore())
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
        val entryStore = entryStore(documentStore)
        val uri = TestUri()
        documentStore.documents[uri.toString()] = YamlCodec.encode(entries)

        val imported = entryStore.importFrom(uri, FileFormat.YAML)
        entryStore.exportTo(uri, FileFormat.YAML, imported)

        val exported = documentStore.documents[uri.toString()]!!
        assertSamePersistedFields(entries, YamlCodec.decode(exported))
        assertFalse(exported.startsWith("entries.enc"))
    }

    @Test
    fun `default store construction does not initialize keystore`() {
        val directory = Files.createTempDirectory("copy-note-entry-store-default-test").toFile()
        directory.deleteOnExit()

        EntryStore(TestApplication(directory))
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
        val entryStore = entryStore(documentStore)
        val uri = TestUri()
        documentStore.documents[uri.toString()] = CsvCodec.encode(entries)

        val imported = entryStore.importFrom(uri, FileFormat.CSV)
        entryStore.exportTo(uri, FileFormat.CSV, imported)

        val exported = documentStore.documents[uri.toString()]!!
        assertSamePersistedFields(entries, CsvCodec.decode(exported))
        assertTrue(exported.startsWith("user,pass,"))
    }

    private fun entryStore(documentStore: DocumentStore): EntryStore =
        EntryStore(
            context = application,
            storeFile = temporaryLegacyFile(),
            encryptedStoreProvider = { FakeEncryptedTextStore() },
            documentStore = documentStore,
        )

    private fun entryStore(storeFile: File, encryptedStore: EncryptedTextStore): EntryStore =
        EntryStore(
            context = application,
            storeFile = storeFile,
            encryptedStoreProvider = { encryptedStore },
            documentStore = FakeDocumentStore(),
        )

    private fun temporaryLegacyFile(contents: String? = null): File {
        val directory = Files.createTempDirectory("copy-note-entry-store-test").toFile()
        return File(directory, "entries.yml").apply {
            if (contents != null) writeText(contents)
            deleteOnExit()
            directory.deleteOnExit()
        }
    }

    private fun assertSamePersistedFields(expected: List<Entry>, actual: List<Entry>) {
        assertEquals(
            expected.map { listOf(it.user, it.pass, it.pinned, it.lastUsedAt) },
            actual.map { listOf(it.user, it.pass, it.pinned, it.lastUsedAt) },
        )
    }

    private class UndeletableFile(path: String) : File(path) {
        override fun delete(): Boolean = false
    }

    private class TestApplication(private val directory: File) : Application() {
        override fun getFilesDir(): File = directory
    }

    private class FakeEncryptedTextStore(
        initialText: String? = null,
        private val failWrites: Boolean = false,
    ) : EncryptedTextStore {
        var text: String? = initialText

        override fun readText(): String? = text

        override fun writeText(value: String) {
            if (failWrites) throw EncryptedFileException("test write failure")
            text = value
        }

        override fun migratePlaintext(plaintextFile: File) {
            if (failWrites) {
                throw EntryStorageException(
                    operation = StorageOperation.MIGRATE,
                    reason = StorageFailureReason.LEGACY_MIGRATION_FAILED,
                )
            }
            val plaintext = plaintextFile.readText()
            writeText(plaintext)
            if (readText() != plaintext) {
                throw EntryStorageException(
                    operation = StorageOperation.MIGRATE,
                    reason = StorageFailureReason.LEGACY_MIGRATION_FAILED,
                )
            }
            plaintextFile.delete()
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
