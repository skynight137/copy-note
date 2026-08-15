package com.copynote.app.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class DatabaseKeyException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal data class WrappedDatabasePassphrase(val iv: ByteArray, val ciphertext: ByteArray)

internal interface DatabaseKeyStorage {
    fun read(name: String): String?

    fun write(name: String, value: String)

    fun clear()
}

internal interface DatabaseKeyProtector {
    fun seal(passphrase: ByteArray): WrappedDatabasePassphrase

    fun open(wrapped: WrappedDatabasePassphrase): ByteArray
}

internal class DatabaseKeyStore
private constructor(
    private val storage: DatabaseKeyStorage,
    private val protector: DatabaseKeyProtector,
    @Suppress("UNUSED_PARAMETER") marker: Unit,
) {
    constructor(
        context: Context
    ) : this(
        storage =
            SharedPreferencesKeyStorage(
                context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            ),
        protector = AndroidKeyProtector(),
        marker = Unit,
    )

    internal constructor(
        storage: DatabaseKeyStorage,
        protector: DatabaseKeyProtector,
    ) : this(storage, protector, Unit)

    fun getOrCreateDatabasePassphrase(): ByteArray {
        val version = storage.read(KEY_VERSION)
        val encodedIv = storage.read(KEY_IV)
        val encodedCiphertext = storage.read(KEY_CIPHERTEXT)
        if (version == null && encodedIv == null && encodedCiphertext == null) {
            val passphrase = ByteArray(PASSPHRASE_BYTES)
            SecureRandom().nextBytes(passphrase)
            return try {
                val wrapped = protector.seal(passphrase)
                storage.write(KEY_VERSION, FORMAT_VERSION.toString())
                storage.write(
                    KEY_IV,
                    Base64.getEncoder().withoutPadding().encodeToString(wrapped.iv),
                )
                storage.write(
                    KEY_CIPHERTEXT,
                    Base64.getEncoder().withoutPadding().encodeToString(wrapped.ciphertext),
                )
                passphrase
            } catch (error: Exception) {
                passphrase.fill(0)
                throw DatabaseKeyException("Database key could not be created.", error)
            }
        }

        if (
            version != FORMAT_VERSION.toString() || encodedIv == null || encodedCiphertext == null
        ) {
            throw DatabaseKeyException("Database key material is incomplete.")
        }

        return try {
            val wrapped =
                WrappedDatabasePassphrase(
                    iv = Base64.getDecoder().decode(encodedIv),
                    ciphertext = Base64.getDecoder().decode(encodedCiphertext),
                )
            require(wrapped.iv.isNotEmpty() && wrapped.ciphertext.isNotEmpty())
            protector.open(wrapped).also { require(it.isNotEmpty()) }
        } catch (error: DatabaseKeyException) {
            throw error
        } catch (error: Exception) {
            throw DatabaseKeyException("Database key material could not be opened.", error)
        }
    }

    internal fun hasStoredDatabasePassphrase(): Boolean =
        storage.read(KEY_VERSION) != null ||
            storage.read(KEY_IV) != null ||
            storage.read(KEY_CIPHERTEXT) != null

    internal fun createDatabasePassphrase(): ByteArray {
        if (hasStoredDatabasePassphrase()) {
            throw DatabaseKeyException("Database key material already exists.")
        }
        return ByteArray(PASSPHRASE_BYTES).also { SecureRandom().nextBytes(it) }
    }

    internal fun storeDatabasePassphrase(passphrase: ByteArray) {
        require(passphrase.isNotEmpty())
        try {
            val wrapped = protector.seal(passphrase)
            storage.write(KEY_VERSION, FORMAT_VERSION.toString())
            storage.write(KEY_IV, Base64.getEncoder().withoutPadding().encodeToString(wrapped.iv))
            storage.write(
                KEY_CIPHERTEXT,
                Base64.getEncoder().withoutPadding().encodeToString(wrapped.ciphertext),
            )
        } catch (error: Exception) {
            throw DatabaseKeyException("Database key could not be stored.", error)
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "encrypted_account_database"
        const val KEY_VERSION = "format_version"
        const val KEY_IV = "wrapped_iv"
        const val KEY_CIPHERTEXT = "wrapped_passphrase"
        const val FORMAT_VERSION = 1
        const val PASSPHRASE_BYTES = 32
    }
}

private class SharedPreferencesKeyStorage(private val preferences: SharedPreferences) :
    DatabaseKeyStorage {
    override fun read(name: String): String? = preferences.getString(name, null)

    override fun write(name: String, value: String) {
        check(preferences.edit().putString(name, value).commit()) {
            "database key preferences could not be written"
        }
    }

    override fun clear() {
        check(preferences.edit().clear().commit()) {
            "database key preferences could not be cleared"
        }
    }
}

private class AndroidKeyProtector : DatabaseKeyProtector {
    override fun seal(passphrase: ByteArray): WrappedDatabasePassphrase {
        val cipher = cipher(Cipher.ENCRYPT_MODE)
        val ciphertext = cipher.doFinal(passphrase)
        return WrappedDatabasePassphrase(cipher.iv, ciphertext)
    }

    override fun open(wrapped: WrappedDatabasePassphrase): ByteArray {
        val cipher = cipher(Cipher.DECRYPT_MODE, wrapped.iv)
        return cipher.doFinal(wrapped.ciphertext)
    }

    private fun cipher(mode: Int, iv: ByteArray? = null): Cipher {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        if (iv == null) {
            cipher.init(mode, key())
        } else {
            cipher.init(mode, key(), GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return cipher
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                .apply {
                    init(
                        KeyGenParameterSpec.Builder(
                                KEY_ALIAS,
                                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                            )
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .build()
                    )
                }
                .generateKey()
        }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw DatabaseKeyException("Database key is unavailable.")
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "copynote.account.database"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}
