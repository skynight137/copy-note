package com.copynote.app.data

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun `encryption asks the cipher provider to generate the IV`() {
        val initializer = RecordingCipherInitializer()

        AesGcmCipher(testKey(), initializer).encrypt("sample text")

        assertNull(initializer.encryptionIv)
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
            kotlin
                .runCatching {
                    cipher.decrypt(byteArrayOf(12) + ByteArray(12) + ByteArray(1))
                }
                .exceptionOrNull()

        assertTrue(exception is EncryptedFileException)
        exception as EncryptedFileException
        assertEquals("Unable to decrypt local data", exception.message)
        assertFalse(exception.message!!.contains("alice@example.test"))
        assertFalse(exception.message!!.contains("sample"))
    }

    @Test
    fun `encrypted write failure is classified as encrypted write failed`() {
        val exception =
            kotlin
                .runCatching {
                    throw EntryStorageException(
                        operation = StorageOperation.SAVE,
                        reason = StorageFailureReason.ENCRYPTED_WRITE_FAILED,
                        cause = IllegalStateException("test write failure"),
                    )
                }
                .exceptionOrNull()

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
    fun `replaces an existing target when rename cannot overwrite it`() {
        val directory = Files.createTempDirectory("copy-note-encrypted-write-test").toFile()
        val target = File(directory, "entries.enc").apply { writeText("old") }
        val source =
            RenameWithoutOverwriteFile(File(directory, "entries.enc.tmp").path).apply {
                writeText("new")
            }

        replaceFile(source, target)

        assertEquals("new", target.readText())
        assertFalse(source.exists())
    }

    @Test
    fun `copies replacement when renames are unavailable`() {
        val directory = Files.createTempDirectory("copy-note-encrypted-copy-test").toFile()
        val target =
            RenameUnavailableFile(File(directory, "entries.enc").path).apply {
                writeText("old")
            }
        val source =
            RenameUnavailableFile(File(directory, "entries.enc.tmp").path).apply {
                writeText("new")
            }

        replaceFile(source, target)

        assertEquals("new", target.readText())
        assertFalse(source.exists())
    }

    private fun testCipher(): AesGcmCipher {
        return AesGcmCipher(testKey())
    }

    private fun testKey(): SecretKeySpec {
        val keyBytes = "0123456789abcdef0123456789abcdef".toByteArray(StandardCharsets.UTF_8)
        return SecretKeySpec(keyBytes, "AES")
    }

    private class RecordingCipherInitializer : AesGcmCipherInitializer {
        var encryptionIv: ByteArray? = ByteArray(0)

        override fun initialize(mode: Int, key: javax.crypto.SecretKey, iv: ByteArray?): Cipher {
            if (mode == Cipher.ENCRYPT_MODE) {
                encryptionIv = iv
            }
            return Cipher.getInstance("AES/GCM/NoPadding").apply {
                if (mode == Cipher.ENCRYPT_MODE) {
                    init(mode, key)
                } else {
                    init(mode, key, javax.crypto.spec.GCMParameterSpec(128, requireNotNull(iv)))
                }
            }
        }
    }

    private class RenameWithoutOverwriteFile(path: String) : File(path) {
        override fun renameTo(destination: File): Boolean {
            if (destination.exists()) return false
            return super.renameTo(destination)
        }
    }

    private class RenameUnavailableFile(path: String) : File(path) {
        override fun renameTo(destination: File): Boolean = false
    }
}
