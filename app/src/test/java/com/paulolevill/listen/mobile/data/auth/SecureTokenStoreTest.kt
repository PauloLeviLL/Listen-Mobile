package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecureTokenStoreTest {

    @Test
    fun saveAndLoad_roundTripsSession() {
        val cipher = FakeTokenCipher()
        val storage = InMemoryTokenStorage()
        val store = SecureTokenStore(cipher, storage)

        val session = sampleSession("jwt-token")
        store.save(session)

        val loaded = store.load()

        assertEquals(session, loaded)
        assertNotNull(storage.read())
        // O payload armazenado não pode conter o token em texto claro.
        assertFalse(storage.read()!!.contains("jwt-token"))
    }

    @Test
    fun saveAndLoad_preservesExpiration() {
        val storage = InMemoryTokenStorage()
        val store = SecureTokenStore(FakeTokenCipher(), storage)

        val session = sampleSession("jwt-token").copy(expiresAtUtc = 1_900_000_000_123L)
        store.save(session)

        assertEquals(1_900_000_000_123L, store.load()?.expiresAtUtc)
    }

    @Test
    fun load_returnsNull_whenNothingStored() {
        val store = SecureTokenStore(FakeTokenCipher(), InMemoryTokenStorage())

        assertNull(store.load())
    }

    @Test
    fun load_returnsNullAndClears_whenPayloadIsNotBase64() {
        val storage = InMemoryTokenStorage()
        val cipher = FakeTokenCipher()
        val store = SecureTokenStore(cipher, storage)

        store.save(sampleSession("jwt-token"))
        storage.write("###not-base64###")

        val loaded = store.load()

        assertNull(loaded)
        assertNull(storage.read())
        assertEquals(1, cipher.deleteKeyCalls)
    }

    @Test
    fun load_returnsNullAndClears_whenJsonDoesNotMatchSchema() {
        val storage = InMemoryTokenStorage()
        val cipher = FakeTokenCipher()
        val store = SecureTokenStore(cipher, storage)

        // JSON válido porém fora do schema de StoredAuthSession.
        storage.write(
            java.util.Base64.getEncoder().encodeToString("{}".toByteArray())
        )

        val loaded = store.load()

        assertNull(loaded)
        assertNull(storage.read())
        assertEquals(1, cipher.deleteKeyCalls)
    }

    @Test
    fun load_returnsNullAndClears_whenCipherDecryptFails() {
        val storage = InMemoryTokenStorage()
        val cipher = FakeTokenCipher()
        val store = SecureTokenStore(cipher, storage)

        store.save(sampleSession("jwt-token"))
        cipher.failDecrypt = true

        val loaded = store.load()

        assertNull(loaded)
        assertNull(storage.read())
        assertEquals(1, cipher.deleteKeyCalls)
    }

    @Test
    fun load_returnsNull_whenStorageReadFails() {
        val storage = InMemoryTokenStorage().apply { failRead = true }
        val store = SecureTokenStore(FakeTokenCipher(), storage)

        assertNull(store.load())
    }

    @Test
    fun clear_removesPayloadAndDeletesKey() {
        val storage = InMemoryTokenStorage()
        val cipher = FakeTokenCipher()
        val store = SecureTokenStore(cipher, storage)

        store.save(sampleSession("jwt-token"))
        store.clear()

        assertNull(storage.read())
        assertEquals(1, storage.clearCalls)
        assertEquals(1, cipher.deleteKeyCalls)
    }

    @Test
    fun clear_doesNotThrow_whenStorageClearFails() {
        val storage = InMemoryTokenStorage().apply { failClear = true }
        val cipher = FakeTokenCipher()
        val store = SecureTokenStore(cipher, storage)

        store.save(sampleSession("jwt-token"))
        store.clear()

        // A falha do storage não pode impedir o logout nem o delete da chave.
        assertEquals(1, cipher.deleteKeyCalls)
        assertTrue(storage.value != null)
    }

    private fun sampleSession(token: String = "jwt-token") = StoredAuthSession(
        token = token,
        expiresAtUtc = 1_800_000_000_000L,
        user = UserProfileResponse(
            id = "user-1",
            username = "paulo",
            name = "Paulo Levi",
            displayName = "Paulo",
            email = "paulo@listen.com",
            avatarUrl = null,
            hasGoogleLinked = false,
            hasPassword = true
        )
    )

    private class FakeTokenCipher : TokenCipher {

        var deleteKeyCalls = 0
            private set

        var failDecrypt = false

        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext

        override fun decrypt(ciphertext: ByteArray): ByteArray {
            if (failDecrypt) throw IllegalStateException("decrypt failure")
            return ciphertext
        }

        override fun deleteKey() {
            deleteKeyCalls++
        }
    }

    private class InMemoryTokenStorage : TokenStorage {

        var value: String? = null
            private set

        var clearCalls = 0
            private set

        var failRead = false
        var failClear = false

        override fun read(): String? {
            if (failRead) throw IllegalStateException("read failure")
            return value
        }

        override fun write(value: String) {
            this.value = value
        }

        override fun clear() {
            if (failClear) throw IllegalStateException("clear failure")
            value = null
            clearCalls++
        }
    }
}