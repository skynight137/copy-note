package com.copynote.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class EncryptedFileException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

internal interface EncryptedTextStore {
    fun readText(): String?

    fun writeText(value: String)

    fun migratePlaintext(plaintextFile: File): Boolean
}

internal class AesGcmCipher(private val key: SecretKey) {

    fun encrypt(value: String): ByteArray {
        return try {
            val iv = ByteArray(IV_SIZE)
            SecureRandom().nextBytes(iv)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_SIZE_BITS, iv))
            val ciphertext = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
            byteArrayOf(IV_SIZE.toByte()) + iv + ciphertext
        } catch (error: Exception) {
            throw EncryptedFileException("Unable to encrypt local data", error)
        }
    }

    fun decrypt(encrypted: ByteArray): String {
        return try {
            val ivSize =
                encrypted.firstOrNull()?.toInt()?.and(0xFF)
                    ?: throw IllegalArgumentException("Missing encrypted data")
            require(ivSize == IV_SIZE) { "Unsupported IV size" }
            require(encrypted.size > 1 + ivSize) { "Missing ciphertext" }
            val iv = encrypted.copyOfRange(1, 1 + ivSize)
            val ciphertext = encrypted.copyOfRange(1 + ivSize, encrypted.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_SIZE_BITS, iv))
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
        } catch (error: EncryptedFileException) {
            throw error
        } catch (error: Exception) {
            throw EncryptedFileException("Unable to decrypt local data", error)
        }
    }

    private companion object {
        const val IV_SIZE = 12
        const val TAG_SIZE_BITS = 128
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

class EncryptedFileStore(context: Context) : EncryptedTextStore {

    private val encryptedFile = File(context.filesDir, "entries.enc")
    private val cipher = AesGcmCipher(loadOrCreateKey())

    override fun readText(): String? {
        if (!encryptedFile.exists()) return null
        return cipher.decrypt(encryptedFile.readBytes())
    }

    override fun writeText(value: String) {
        val temporaryFile = File(encryptedFile.parentFile, "${encryptedFile.name}.tmp")
        try {
            temporaryFile.writeBytes(cipher.encrypt(value))
            if (!temporaryFile.renameTo(encryptedFile)) {
                throw IOException("Unable to replace encrypted local data")
            }
        } catch (error: EncryptedFileException) {
            temporaryFile.delete()
            throw error
        } catch (error: Exception) {
            temporaryFile.delete()
            throw EncryptedFileException("Unable to write encrypted local data", error)
        }
    }

    override fun migratePlaintext(plaintextFile: File): Boolean {
        if (!plaintextFile.exists()) return false
        return try {
            val plaintext = plaintextFile.readText()
            writeText(plaintext)
            if (readText() != plaintext) return false
            plaintextFile.delete()
        } catch (_: Exception) {
            false
        }
    }

    private fun loadOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existingKey != null) return existingKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "copy-note-entry-storage"
    }
}
