package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuthSessionRestoreTest {

    private lateinit var tokenStore: FakeTokenStore
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        tokenStore = FakeTokenStore()
        AuthSession.initialize(tokenStore)

        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun restore_validSession_publishesLoggedIn() = runTest {
        tokenStore.save(validSession(token = "jwt-restored"))

        AuthSession.restoreAwaiting()

        assertTrue(AuthSession.isLoggedIn)

        val state = AuthSession.state.value
        assertTrue(state is AuthUiState.LoggedIn)
        assertEquals("paulo", (state as AuthUiState.LoggedIn).user.username)
        assertEquals("jwt-restored", AuthSession.currentTokenOrNull())
    }

    @Test
    fun restore_withoutSession_publishesLoggedOut() = runTest {
        AuthSession.restoreAwaiting()

        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun restore_expiredSession_clearsStoreAndPublishesLoggedOut() = runTest {
        tokenStore.save(
            validSession(token = "jwt-expired").copy(expiresAtUtc = 1L)
        )

        AuthSession.restoreAwaiting()

        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertNull(tokenStore.stored)
        assertEquals(1, tokenStore.clearCalls)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun restore_blankToken_clearsStoreAndPublishesLoggedOut() = runTest {
        tokenStore.save(validSession(token = ""))

        AuthSession.restoreAwaiting()

        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertNull(tokenStore.stored)
        assertEquals(1, tokenStore.clearCalls)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun restore_corruptedStorage_publishesLoggedOut() = runTest {
        // Simula armazenamento corrompido: o load lança e o restore
        // trata como ausência de sessão (o SecureTokenStore real já
        // auto-limpa payload inválido; ver SecureTokenStoreTest).
        tokenStore.throwOnLoad = true

        AuthSession.restoreAwaiting()

        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun restore_withNetworkUnavailable_preservesValidSession() = runTest {
        tokenStore.save(validSession(token = "jwt-offline"))

        // Simula rede indisponível: servidor desligado.
        server.shutdown()

        AuthSession.restoreAwaiting()

        // Falha de rede não pode declarar a sessão expirada.
        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-offline", AuthSession.currentTokenOrNull())
        assertEquals(AuthUiState.LoggedIn(tokenStore.stored!!.user), AuthSession.state.value)
    }

    @Test
    fun restore_makesNoNetworkCalls() = runTest {
        tokenStore.save(validSession(token = "jwt-local-only"))

        AuthSession.restoreAwaiting()

        assertTrue(AuthSession.isLoggedIn)
        // A restauração é puramente local: nenhuma requisição HTTP.
        assertEquals(0, server.requestCount)
    }

    @Test
    fun repeatedInitializeAndRestore_cycles_stayLoggedIn() = runTest {
        tokenStore.save(validSession(token = "jwt-cycle"))

        // Simula recriações de activity (rotação): o ciclo
        // initialize + restore repetido converge sempre para o mesmo
        // estado, sem perder a sessão nem limpar o store.
        repeat(3) {
            AuthSession.initialize(tokenStore)
            assertEquals(AuthUiState.Unknown, AuthSession.state.value)

            AuthSession.restoreAwaiting()
        }

        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-cycle", AuthSession.currentTokenOrNull())
        assertEquals(0, tokenStore.clearCalls)
    }

    private fun validSession(token: String) = StoredAuthSession(
        token = token,
        // Sempre no futuro, independentemente da data de execução.
        expiresAtUtc = Long.MAX_VALUE / 2,
        user = UserProfileResponse(
            id = "user-1",
            username = "paulo",
            name = "Paulo Levi",
            email = "paulo@listen.com",
            hasPassword = true
        )
    )
}
