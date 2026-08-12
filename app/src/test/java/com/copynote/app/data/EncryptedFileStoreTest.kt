package com.copynote.app.data

import java.nio.charset.StandardCharsets
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private fun testCipher(): AesGcmCipher {
        val keyBytes = "0123456789abcdef0123456789abcdef".toByteArray(StandardCharsets.UTF_8)
        return AesGcmCipher(SecretKeySpec(keyBytes, "AES"))
    }
}
