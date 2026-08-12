package com.copynote.app.data

import java.nio.charset.StandardCharsets
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EncryptedFileStoreTest {

    @Test
    fun `encrypting and decrypting returns the original text`() {
        val cipher = testCipher()
        val plaintext = "user: alice@example.test\npass: sample"

        val encrypted = cipher.encrypt(plaintext)

        assertEquals(plaintext, cipher.decrypt(encrypted))
    }

    @Test
    fun `encrypting the same plaintext twice produces different ciphertext`() {
        val cipher = testCipher()
        val plaintext = "same sample text"

        val first = cipher.encrypt(plaintext)
        val second = cipher.encrypt(plaintext)

        assertFalse(first.contentEquals(second))
    }

    @Test(expected = EncryptedFileException::class)
    fun `tampered ciphertext throws a controlled exception`() {
        val cipher = testCipher()
        val encrypted = cipher.encrypt("sample text")
        encrypted[encrypted.lastIndex] = (encrypted.last().toInt() xor 0x01).toByte()

        cipher.decrypt(encrypted)
    }

    @Test
    fun `tampered ciphertext classification preserves a generic message`() {
        val cipher = testCipher()
        val exception =
            kotlin.runCatching {
                cipher.decrypt(byteArrayOf(12) + ByteArray(12) + ByteArray(1))
            }.exceptionOrNull()

        assertTrue(exception is EncryptedFileException)
        exception as EncryptedFileException
        assertEquals("Unable to decrypt local data", exception.message)
        assertFalse(exception.message!!.contains("alice@example.test"))
        assertFalse(exception.message!!.contains("sample"))
    }

    @Test
    fun `encrypted write failure is classified as encrypted write failed`() {
        val exception =
            kotlin.runCatching {
                throw EntryStorageException(
                    operation = StorageOperation.SAVE,
                    reason = StorageFailureReason.ENCRYPTED_WRITE_FAILED,
                    cause = IllegalStateException("test write failure"),
                )
            }.exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        exception as EntryStorageException
        assertEquals(StorageOperation.SAVE, exception.operation)
        assertEquals(StorageFailureReason.ENCRYPTED_WRITE_FAILED, exception.reason)
        assertEquals("Local storage operation failed", exception.message)
        assertFalse(
            exception.toString().contains("alice@example.test") ||
                exception.toString().contains("sample")
        )
    }

    @Test
    fun `encrypted store boundary classifies unreadable ciphertext`() {
        val context = FakeContext(tamperedEncryptedBytes = byteArrayOf(12) + ByteArray(12) + ByteArray(1))
        val store = EncryptedFileStore(context)

        val exception =
            kotlin.runCatching {
                store.readText()
            }.exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        exception as EntryStorageException
        assertEquals(StorageOperation.LOAD, exception.operation)
        assertEquals(StorageFailureReason.ENCRYPTED_DATA_UNREADABLE, exception.reason)
        assertEquals("Local storage operation failed", exception.message)
        assertFalse(exception.toString().contains("alice@example.test"))
        assertFalse(exception.toString().contains("sample"))
    }

    @Test
    fun `encrypted store boundary classifies write failures without leaking plaintext`() {
        val context = FakeContext(failEncryptedWrite = true)
        val store = EncryptedFileStore(context)
        val plaintext = "user: alice@example.test\npass: sample"

        val exception =
            kotlin.runCatching {
                store.writeText(plaintext)
            }.exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        exception as EntryStorageException
        assertEquals(StorageOperation.SAVE, exception.operation)
        assertEquals(StorageFailureReason.ENCRYPTED_WRITE_FAILED, exception.reason)
        assertEquals("Local storage operation failed", exception.message)
        assertFalse(exception.toString().contains("alice@example.test"))
        assertFalse(exception.toString().contains("sample"))
    }

    private class FakeContext(
        private val tamperedEncryptedBytes: ByteArray? = null,
        private val failEncryptedWrite: Boolean = false,
    ) : android.test.mock.MockContext() {
        override fun getFilesDir(): java.io.File {
            val dir = java.nio.file.Files.createTempDirectory("encrypted-store-test").toFile()
            dir.deleteOnExit()
            return dir
        }

        override fun getContentResolver(): android.content.ContentResolver {
            throw UnsupportedOperationException()
        }

        override fun getApplicationContext(): android.content.Context = this

        fun seedEncryptedFile(store: EncryptedFileStore) {
            val fileField = EncryptedFileStore::class.java.getDeclaredField("encryptedFile")
            fileField.isAccessible = true
            val file = fileField.get(store) as File
            if (tamperedEncryptedBytes != null) {
                file.writeBytes(tamperedEncryptedBytes)
            }
        }
    }

    private fun testCipher(): AesGcmCipher {
        val keyBytes = "0123456789abcdef0123456789abcdef".toByteArray(StandardCharsets.UTF_8)
        return AesGcmCipher(SecretKeySpec(keyBytes, "AES"))
    }
}
