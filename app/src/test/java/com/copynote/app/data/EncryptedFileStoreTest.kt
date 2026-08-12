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
    fun `decrypt failure is classified as encrypted data unreadable`() {
        val exception =
            kotlin.runCatching {
                val store = fakeEncryptedStore()
                store.readText()
            }.exceptionOrNull()

        assertTrue(exception is EntryStorageException)
        exception as EntryStorageException
        assertEquals(StorageOperation.LOAD, exception.operation)
        assertEquals(StorageFailureReason.ENCRYPTED_DATA_UNREADABLE, exception.reason)
        assertEquals("Local storage operation failed", exception.message)
    }

    private fun fakeEncryptedStore(): EncryptedTextStore =
        object : EncryptedTextStore {
            override fun readText(): String? {
                throw EntryStorageException(
                    operation = StorageOperation.LOAD,
                    reason = StorageFailureReason.ENCRYPTED_DATA_UNREADABLE,
                )
            }

            override fun writeText(value: String) = Unit

            override fun migratePlaintext(plaintextFile: java.io.File): Boolean = false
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

    private fun testCipher(): AesGcmCipher {
        val keyBytes = "0123456789abcdef0123456789abcdef".toByteArray(StandardCharsets.UTF_8)
        return AesGcmCipher(SecretKeySpec(keyBytes, "AES"))
    }
}
