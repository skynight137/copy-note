package com.copynote.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class EncryptedFileException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

internal interface EncryptedTextStore {
    fun readText(): String?

    fun writeText(value: String)

    fun migratePlaintext(plaintextFile: File)
}

internal fun interface AesGcmCipherInitializer {
    fun initialize(mode: Int, key: SecretKey, iv: ByteArray?): Cipher
}

private object DefaultAesGcmCipherInitializer : AesGcmCipherInitializer {
    override fun initialize(mode: Int, key: SecretKey, iv: ByteArray?): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        if (mode == Cipher.ENCRYPT_MODE) {
            cipher.init(mode, key)
        } else {
            cipher.init(
                mode,
                key,
                GCMParameterSpec(128, requireNotNull(iv)),
            )
        }
        return cipher
    }
}

internal fun replaceFile(source: File, target: File) {
    if (source.renameTo(target)) return

    val backup = File(target.parentFile, "${target.name}.bak")
    if (backup.exists() && !backup.delete()) {
        throw IOException("Unable to replace encrypted local data")
    }

    val hadTarget = target.exists()
    if (hadTarget && !target.renameTo(backup)) {
        try {
            target.copyTo(backup, overwrite = true)
            if (!target.delete()) {
                throw IOException("Unable to replace encrypted local data")
            }
        } catch (error: Exception) {
            backup.delete()
            throw IOException("Unable to replace encrypted local data", error)
        }
    }

    try {
        if (!source.renameTo(target)) {
            source.copyTo(target, overwrite = true)
            if (!source.delete()) {
                throw IOException("Unable to replace encrypted local data")
            }
        }
    } catch (error: IOException) {
        target.delete()
        if (hadTarget && backup.exists()) {
            backup.renameTo(target)
        }
        throw error
    }

    backup.delete()
}

internal class AesGcmCipher(
    private val key: SecretKey,
    private val cipherInitializer: AesGcmCipherInitializer = DefaultAesGcmCipherInitializer,
) {

    fun encrypt(value: String): ByteArray {
        return try {
            val cipher = cipherInitializer.initialize(Cipher.ENCRYPT_MODE, key, null)
            val iv = cipher.iv
            require(iv.size == IV_SIZE) { "Unsupported IV size" }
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
            val cipher = cipherInitializer.initialize(Cipher.DECRYPT_MODE, key, iv)
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
        } catch (error: EncryptedFileException) {
            throw error
        } catch (error: Exception) {
            throw EncryptedFileException("Unable to decrypt local data", error)
        }
    }

    private companion object {
        const val IV_SIZE = 12
    }
}

class EncryptedFileStore(context: Context) : EncryptedTextStore {

    private val encryptedFile = File(context.filesDir, "entries.enc")
    private val cipher = AesGcmCipher(loadOrCreateKey())

    override fun readText(): String? {
        if (!encryptedFile.exists()) return null
        return try {
            cipher.decrypt(encryptedFile.readBytes())
        } catch (error: EncryptedFileException) {
            throw EntryStorageException(
                operation = StorageOperation.LOAD,
                reason = StorageFailureReason.ENCRYPTED_DATA_UNREADABLE,
                cause = error,
            )
        }
    }

    override fun writeText(value: String) {
        val temporaryFile = File(encryptedFile.parentFile, "${encryptedFile.name}.tmp")
        try {
            temporaryFile.writeBytes(cipher.encrypt(value))
            replaceFile(temporaryFile, encryptedFile)
        } catch (error: EncryptedFileException) {
            temporaryFile.delete()
            throw EntryStorageException(
                operation = StorageOperation.SAVE,
                reason = StorageFailureReason.ENCRYPTED_WRITE_FAILED,
                cause = error,
            )
        } catch (error: Exception) {
            temporaryFile.delete()
            throw EntryStorageException(
                operation = StorageOperation.SAVE,
                reason = StorageFailureReason.ENCRYPTED_WRITE_FAILED,
                cause = error,
            )
        }
    }

    override fun migratePlaintext(plaintextFile: File) {
        if (!plaintextFile.exists()) return
        val plaintext =
            try {
                plaintextFile.readText()
            } catch (error: Exception) {
                throw EntryStorageException(
                    operation = StorageOperation.MIGRATE,
                    reason = StorageFailureReason.LEGACY_MIGRATION_FAILED,
                    cause = error,
                )
            }
        try {
            writeText(plaintext)
            if (readText() != plaintext) {
                throw EntryStorageException(
                    operation = StorageOperation.MIGRATE,
                    reason = StorageFailureReason.LEGACY_MIGRATION_FAILED,
                )
            }
            if (!plaintextFile.delete()) {
                throw EntryStorageException(
                    operation = StorageOperation.MIGRATE,
                    reason = StorageFailureReason.LEGACY_DELETE_FAILED,
                )
            }
        } catch (error: EntryStorageException) {
            if (error.reason == StorageFailureReason.LEGACY_DELETE_FAILED) throw error
            throw EntryStorageException(
                operation = StorageOperation.MIGRATE,
                reason = StorageFailureReason.LEGACY_MIGRATION_FAILED,
                cause = error.cause ?: error,
            )
        } catch (error: Exception) {
            throw EntryStorageException(
                operation = StorageOperation.MIGRATE,
                reason = StorageFailureReason.LEGACY_MIGRATION_FAILED,
                cause = error,
            )
        }
    }

    private fun loadOrCreateKey(): SecretKey {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existingKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existingKey != null) return existingKey

            val generator =
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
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
        } catch (error: Exception) {
            throw EntryStorageException(
                operation = StorageOperation.LOAD,
                reason = StorageFailureReason.KEYSTORE_UNAVAILABLE,
                cause = error,
            )
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "copy-note-entry-storage"
    }
}
