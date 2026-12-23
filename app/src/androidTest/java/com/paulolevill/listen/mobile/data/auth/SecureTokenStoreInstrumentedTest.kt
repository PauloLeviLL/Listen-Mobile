package com.paulolevill.listen.mobile.data.auth

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore

/**
 * Instrumented smoke test do SecureTokenStore com o Android Keystore real.
 *
 * Run with:
 * .\gradlew.bat :app:connectedDebugAndroidTest --tests com.paulolevill.listen.mobile.data.auth.SecureTokenStoreInstrumentedTest
 *
 * Requires a connected device/emulator.
 */
@RunWith(AndroidJUnit4::class)
class SecureTokenStoreInstrumentedTest {

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun saveAndLoad_roundTripsSessionAcrossStoreInstances() {
        val store = SecureTokenStore.create(context)
        store.clear()

        val session = sampleSession("jwt-token-instrumented")
        store.save(session)

        // Nova instância simula reinicialização do aplicativo.
        val reloaded = SecureTokenStore.create(context).load()

        assertNotNull(reloaded)
        assertEquals(session, reloaded)

        SecureTokenStore.create(context).clear()
    }

    @Test
    fun load_returnsNull_whenPayloadTampered() {
        val store = SecureTokenStore.create(context)
        store.clear()
        store.save(sampleSession("token-a"))

        // Adultera o payload diretamente no storage.
        SharedPreferencesTokenStorage(context).write("###not-base64###")

        val result = SecureTokenStore.create(context).load()

        assertNull(result)

        SecureTokenStore.create(context).clear()
    }

    @Test
    fun load_returnsNull_whenKeystoreKeyLost() {
        val store = SecureTokenStore.create(context)
        store.clear()
        store.save(sampleSession("token-b"))

        // Simula perda de chave (ex.: invalidação pelo OEM).
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(KeystoreTokenCipher.DEFAULT_KEY_ALIAS)) {
            keyStore.deleteEntry(KeystoreTokenCipher.DEFAULT_KEY_ALIAS)
        }

        val result = SecureTokenStore.create(context).load()

        assertNull(result)

        // A tentativa de leitura sem chave não pode recriar o alias.
        assertFalse(keyStore.containsAlias(KeystoreTokenCipher.DEFAULT_KEY_ALIAS))
        assertNull(SharedPreferencesTokenStorage(context).read())

        SecureTokenStore.create(context).clear()
    }

    @Test
    fun decrypt_withMissingKey_doesNotCreateKey() {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        SecureTokenStore.create(context).clear()
        assertFalse(keyStore.containsAlias(KeystoreTokenCipher.DEFAULT_KEY_ALIAS))

        val cipher = KeystoreTokenCipher()
        assertThrows(IllegalStateException::class.java) {
            cipher.decrypt(ByteArray(12 + 16))
        }

        assertFalse(keyStore.containsAlias(KeystoreTokenCipher.DEFAULT_KEY_ALIAS))
    }

    @Test
    fun clear_removesStoredPayload() {
        val store = SecureTokenStore.create(context)
        store.clear()
        store.save(sampleSession("token-c"))

        val result = store.clear()

        assertEquals(RemovalResult.CONFIRMED, result)
        assertNull(SecureTokenStore.create(context).load())
        assertNull(SharedPreferencesTokenStorage(context).read())

        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        assertFalse(keyStore.containsAlias(KeystoreTokenCipher.DEFAULT_KEY_ALIAS))
    }

    @Test
    fun deleteKey_returnsConfirmed_whenAliasIsAbsent() {
        SecureTokenStore.create(context).clear()

        val result = KeystoreTokenCipher().deleteKey()

        assertTrue(result == RemovalResult.CONFIRMED)
    }

    private fun sampleSession(token: String) = StoredAuthSession(
        token = token,
        expiresAtUtc = 1_800_000_000_000L,
        user = UserProfileResponse(
            id = "user-1",
            username = "paulo",
            name = "Paulo Levi",
            email = "paulo@listen.com",
            hasPassword = true
        )
    )
}