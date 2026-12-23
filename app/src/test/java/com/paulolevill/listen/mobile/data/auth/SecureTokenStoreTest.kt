package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
    fun save_throwsTokenPersistenceException_whenEncryptionFails() {
        val cipher = FakeTokenCipher().apply { failEncrypt = true }
        val storage = InMemoryTokenStorage()
        val store = SecureTokenStore(cipher, storage)

        try {
            store.save(sampleSession("jwt-token"))
            fail("save deveria falhar quando a criptografia falha")
        } catch (expected: TokenPersistenceException) {
            assertTrue(expected.cause is IllegalStateException)
        }

        assertNull(storage.read())
        assertEquals(0, storage.writeCalls)
    }

    @Test
    fun save_throwsTokenPersistenceException_whenStorageWriteIsNotConfirmed() {
        val storage = InMemoryTokenStorage().apply {
            throwTokenPersistenceOnWrite = true
        }
        val store = SecureTokenStore(FakeTokenCipher(), storage)

        try {
            store.save(sampleSession("jwt-token"))
            fail("save deveria propagar a falha de persistência não confirmada")
        } catch (expected: TokenPersistenceException) {
            assertNull(expected.cause)
        }

        assertNull(storage.read())
    }

    @Test
    fun save_wrapsUnexpectedStorageExceptionInTokenPersistenceException() {
        val storage = InMemoryTokenStorage().apply { failWrite = true }
        val store = SecureTokenStore(FakeTokenCipher(), storage)

        try {
            store.save(sampleSession("jwt-token"))
            fail("save deveria falhar quando o storage lança exceção")
        } catch (expected: TokenPersistenceException) {
            assertTrue(expected.cause is IllegalStateException)
        }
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
        // A falha de decrypt não pode gerar uma nova chave.
        assertEquals(1, cipher.encryptCalls)
    }

    @Test
    fun load_returnsNullAndDoesNotRecreateKey_whenKeyIsMissing() {
        val storage = InMemoryTokenStorage()
        val cipher = FakeTokenCipher()
        val store = SecureTokenStore(cipher, storage)

        store.save(sampleSession("jwt-token"))
        cipher.keyMissing = true

        val loaded = store.load()

        assertNull(loaded)
        assertNull(storage.read())
        assertEquals(1, cipher.encryptCalls)
        assertEquals(1, cipher.deleteKeyCalls)
    }

    @Test
    fun load_returnsNull_whenStorageReadFails() {
        val storage = InMemoryTokenStorage().apply { failRead = true }
        val store = SecureTokenStore(FakeTokenCipher(), storage)

        assertNull(store.load())
    }

    @Test
    fun clear_removesPayloadAndDeletesKey_returnsConfirmed() {
        val storage = InMemoryTokenStorage()
        val cipher = FakeTokenCipher()
        val store = SecureTokenStore(cipher, storage)

        store.save(sampleSession("jwt-token"))
        val result = store.clear()

        assertEquals(RemovalResult.CONFIRMED, result)
        assertNull(storage.read())
        assertEquals(1, storage.clearCalls)
        assertEquals(1, cipher.deleteKeyCalls)
    }

    @Test
    fun clear_deletesKeyBeforeClearingPayload() {
        val events = mutableListOf<String>()
        val storage = InMemoryTokenStorage(events)
        val cipher = FakeTokenCipher(events)
        val store = SecureTokenStore(cipher, storage)

        store.save(sampleSession("jwt-token"))
        events.clear()

        store.clear()

        assertEquals(listOf("deleteKey", "clear"), events)
    }

    @Test
    fun clear_returnsConfirmed_whenKeyConfirmedAndPayloadFailed() {
        val cipher = FakeTokenCipher().apply {
            deleteKeyResult = RemovalResult.CONFIRMED
        }
        val storage = InMemoryTokenStorage().apply {
            clearResult = RemovalResult.FAILED
        }
        val store = SecureTokenStore(cipher, storage)

        assertEquals(RemovalResult.CONFIRMED, store.clear())
    }

    @Test
    fun clear_returnsConfirmed_whenKeyFailedAndPayloadConfirmed() {
        val cipher = FakeTokenCipher().apply {
            deleteKeyResult = RemovalResult.FAILED
        }
        val storage = InMemoryTokenStorage().apply {
            clearResult = RemovalResult.CONFIRMED
        }
        val store = SecureTokenStore(cipher, storage)

        assertEquals(RemovalResult.CONFIRMED, store.clear())
        assertNull(storage.read())
    }

    @Test
    fun clear_returnsIndeterminate_whenKeyIndeterminateAndPayloadFailed() {
        val cipher = FakeTokenCipher().apply {
            deleteKeyResult = RemovalResult.INDETERMINATE
        }
        val storage = InMemoryTokenStorage().apply {
            clearResult = RemovalResult.FAILED
        }
        val store = SecureTokenStore(cipher, storage)

        assertEquals(RemovalResult.INDETERMINATE, store.clear())
    }

    @Test
    fun clear_returnsIndeterminate_whenKeyFailedAndPayloadIndeterminate() {
        val cipher = FakeTokenCipher().apply {
            deleteKeyResult = RemovalResult.FAILED
        }
        val storage = InMemoryTokenStorage().apply {
            clearResult = RemovalResult.INDETERMINATE
        }
        val store = SecureTokenStore(cipher, storage)

        assertEquals(RemovalResult.INDETERMINATE, store.clear())
    }

    @Test
    fun clear_returnsFailed_whenBothLayersFailed() {
        val cipher = FakeTokenCipher().apply {
            deleteKeyResult = RemovalResult.FAILED
        }
        val storage = InMemoryTokenStorage().apply {
            clearResult = RemovalResult.FAILED
        }
        val store = SecureTokenStore(cipher, storage)

        assertEquals(RemovalResult.FAILED, store.clear())
    }

    @Test
    fun clear_continuesToPayload_whenKeyDeletionThrows() {
        val cipher = FakeTokenCipher().apply { throwOnDeleteKey = true }
        val storage = InMemoryTokenStorage().apply {
            clearResult = RemovalResult.CONFIRMED
        }
        val store = SecureTokenStore(cipher, storage)

        val result = store.clear()

        assertEquals(RemovalResult.CONFIRMED, result)
        assertEquals(1, storage.clearCalls)
        assertNull(storage.read())
    }

    @Test
    fun clear_returnsIndeterminate_whenKeyAndPayloadThrow() {
        val cipher = FakeTokenCipher().apply { throwOnDeleteKey = true }
        val storage = InMemoryTokenStorage().apply { failClear = true }
        val store = SecureTokenStore(cipher, storage)

        assertEquals(RemovalResult.INDETERMINATE, store.clear())
    }

    @Test
    fun clear_doesNotThrow_whenStorageClearFails() {
        val storage = InMemoryTokenStorage().apply { failClear = true }
        val cipher = FakeTokenCipher()
        val store = SecureTokenStore(cipher, storage)

        store.save(sampleSession("jwt-token"))
        val result = store.clear()

        // A falha do storage não pode impedir o delete da chave.
        assertEquals(RemovalResult.CONFIRMED, result)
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

    private class FakeTokenCipher(
        private val events: MutableList<String> = mutableListOf()
    ) : TokenCipher {

        var deleteKeyCalls = 0
            private set

        var encryptCalls = 0
            private set

        var failDecrypt = false

        var keyMissing = false

        var failEncrypt = false

        var throwOnDeleteKey = false

        var deleteKeyResult = RemovalResult.CONFIRMED

        override fun encrypt(plaintext: ByteArray): ByteArray {
            events += "encrypt"
            encryptCalls++
            if (failEncrypt) throw IllegalStateException("encrypt failure")
            return plaintext
        }

        override fun decrypt(ciphertext: ByteArray): ByteArray {
            events += "decrypt"
            if (keyMissing) throw IllegalStateException("key missing")
            if (failDecrypt) throw IllegalStateException("decrypt failure")
            return ciphertext
        }

        override fun deleteKey(): RemovalResult {
            events += "deleteKey"
            deleteKeyCalls++
            if (throwOnDeleteKey) throw IllegalStateException("delete key failure")
            return deleteKeyResult
        }
    }

    private class InMemoryTokenStorage(
        private val events: MutableList<String> = mutableListOf()
    ) : TokenStorage {

        var value: String? = null
            private set

        var writeCalls = 0
            private set

        var clearCalls = 0
            private set

        var failRead = false
        var failWrite = false
        var throwTokenPersistenceOnWrite = false
        var failClear = false
        var clearResult = RemovalResult.CONFIRMED

        override fun read(): String? {
            if (failRead) throw IllegalStateException("read failure")
            return value
        }

        override fun write(value: String) {
            events += "write"
            writeCalls++
            if (throwTokenPersistenceOnWrite) {
                throw TokenPersistenceException("write unconfirmed")
            }
            if (failWrite) throw IllegalStateException("write failure")
            this.value = value
        }

        override fun clear(): RemovalResult {
            events += "clear"
            if (failClear) throw IllegalStateException("clear failure")
            clearCalls++
            return when (clearResult) {
                RemovalResult.CONFIRMED -> {
                    value = null
                    RemovalResult.CONFIRMED
                }
                RemovalResult.FAILED -> RemovalResult.FAILED
                RemovalResult.INDETERMINATE -> RemovalResult.INDETERMINATE
            }
        }
    }
}
