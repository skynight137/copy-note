package com.copynote.app.data

import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseKeyStoreTest {

    @Test
    fun `first access creates and later access reuses the same passphrase`() {
        val storage = FakeStorage()
        val store = DatabaseKeyStore(storage, FakeProtector())

        val first = store.getOrCreateDatabasePassphrase()
        val second = store.getOrCreateDatabasePassphrase()

        assertTrue(first.isNotEmpty())
        assertArrayEquals(first, second)
        assertNotNull(storage.values["wrapped_iv"])
        assertNotNull(storage.values["wrapped_passphrase"])
        assertFalse(
            storage.values.values.any {
                it?.contains(Base64.getEncoder().encodeToString(first)) == true
            }
        )
    }

    @Test
    fun `malformed wrapped value fails without generating a replacement`() {
        val storage =
            FakeStorage(
                mutableMapOf(
                    "format_version" to "1",
                    "wrapped_iv" to "not-base64",
                    "wrapped_passphrase" to "ciphertext",
                )
            )
        val protector = FakeProtector()
        val store = DatabaseKeyStore(storage, protector)

        val exception = runCatching { store.getOrCreateDatabasePassphrase() }.exceptionOrNull()

        assertTrue(exception is DatabaseKeyException)
        assertFalse(protector.sealed)
        assertTrue(storage.values["wrapped_iv"] == "not-base64")
    }

    @Test
    fun `unavailable key fails without replacing existing wrapped value`() {
        val storage =
            FakeStorage(
                mutableMapOf(
                    "format_version" to "1",
                    "wrapped_iv" to "iv",
                    "wrapped_passphrase" to "ciphertext",
                )
            )
        val protector = FakeProtector(openFailure = true)
        val store = DatabaseKeyStore(storage, protector)

        val exception = runCatching { store.getOrCreateDatabasePassphrase() }.exceptionOrNull()

        assertTrue(exception is DatabaseKeyException)
        assertFalse(protector.sealed)
        assertTrue(storage.values["wrapped_passphrase"] == "ciphertext")
    }

    private class FakeStorage(val values: MutableMap<String, String?> = mutableMapOf()) :
        DatabaseKeyStorage {
        override fun read(name: String): String? = values[name]

        override fun write(name: String, value: String) {
            values[name] = value
        }

        override fun clear() {
            values.clear()
        }
    }

    private class FakeProtector(private val openFailure: Boolean = false) : DatabaseKeyProtector {
        var sealed = false

        override fun seal(passphrase: ByteArray): WrappedDatabasePassphrase {
            sealed = true
            return WrappedDatabasePassphrase(byteArrayOf(1, 2, 3), passphrase.reversedArray())
        }

        override fun open(wrapped: WrappedDatabasePassphrase): ByteArray {
            if (openFailure) throw IllegalStateException("key unavailable")
            return wrapped.ciphertext.reversedArray()
        }
    }
}
