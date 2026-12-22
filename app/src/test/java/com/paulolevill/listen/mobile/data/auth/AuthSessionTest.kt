package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.ListenApi
import com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

class AuthSessionTest {

    private lateinit var server: MockWebServer
    private lateinit var api: ListenApi
    private lateinit var tokenStore: FakeTokenStore

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()

        api = ApiClient.createApi(server.url("/").toString())
        tokenStore = FakeTokenStore()

        AuthSession.initialize(tokenStore)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun login_success_persistsSessionAndPublishesLoggedIn() = runTest {
        server.enqueue(jsonResponse(authResponseJson(token = "jwt-123")))

        val result = AuthSession.login(api, "paulo@listen.com", "senha123")

        assertTrue(result is ApiResult.Success)
        val user = (result as ApiResult.Success).data
        assertEquals("paulo", user.username)
        assertEquals("Paulo Levi", user.name)

        val session = tokenStore.stored
        assertNotNull(session)
        assertEquals("jwt-123", session!!.token)
        assertEquals(
            Instant.parse("2099-01-15T10:30:00Z").toEpochMilli(),
            session.expiresAtUtc
        )
        assertEquals("paulo", session.user.username)
        assertEquals(1, tokenStore.saveCalls)

        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-123", AuthSession.currentTokenOrNull())

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/auth/login", request.path)

        val body = request.body.readUtf8()
        assertTrue(body.contains("\"email\":\"paulo@listen.com\""))
        assertTrue(body.contains("\"password\":\"senha123\""))
    }

    @Test
    fun login_unauthorized_returnsApiMessageAndKeepsLoggedOut() = runTest {
        server.enqueue(
            errorResponse(401, "E-mail ou senha inválidos.")
        )

        val result = AuthSession.login(api, "paulo@listen.com", "senhaerrada")

        assertTrue(result is ApiResult.HttpError)
        val error = result as ApiResult.HttpError
        assertEquals(401, error.code)
        assertEquals("E-mail ou senha inválidos.", error.apiMessage)

        assertFalse(AuthSession.isLoggedIn)
        assertNull(tokenStore.stored)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun login_networkFailure_returnsNetworkErrorAndKeepsLoggedOut() = runTest {
        // Derruba o servidor para simular falha de rede.
        server.shutdown()

        val result = AuthSession.login(api, "paulo@listen.com", "senha123")

        assertTrue(result is ApiResult.NetworkError)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(tokenStore.stored)
    }

    @Test
    fun register_success_persistsSessionAndSendsExpectedBody() = runTest {
        server.enqueue(jsonResponse(authResponseJson(token = "jwt-456")))

        val result = AuthSession.register(
            api,
            RegisterRequest(
                name = "Paulo Levi",
                email = "paulo@listen.com",
                password = "senha123"
            )
        )

        assertTrue(result is ApiResult.Success)

        val session = tokenStore.stored
        assertNotNull(session)
        assertEquals("jwt-456", session!!.token)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/auth/register", request.path)

        val body = request.body.readUtf8()
        assertTrue(body.contains("\"name\":\"Paulo Levi\""))
        assertTrue(body.contains("\"email\":\"paulo@listen.com\""))
        assertTrue(body.contains("\"password\":\"senha123\""))
        assertFalse(body.contains("confirmPassword"))
        assertFalse(body.contains("username"))
    }

    @Test
    fun register_badRequest_returnsApiMessage() = runTest {
        server.enqueue(
            errorResponse(400, "Informe um nome com pelo menos 2 caracteres.")
        )

        val result = AuthSession.register(
            api,
            RegisterRequest(name = "P", email = "a@b.com", password = "senha123")
        )

        assertTrue(result is ApiResult.HttpError)
        val error = result as ApiResult.HttpError
        assertEquals(400, error.code)
        assertEquals("Informe um nome com pelo menos 2 caracteres.", error.apiMessage)

        assertFalse(AuthSession.isLoggedIn)
        assertNull(tokenStore.stored)
    }

    @Test
    fun login_invalidExpiration_returnsInvalidResponse() = runTest {
        server.enqueue(
            jsonResponse(authResponseJson(expiresAtUtc = "not-a-date"))
        )

        val result = AuthSession.login(api, "a@b.com", "senha123")

        assertTrue(result is ApiResult.InvalidResponse)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(tokenStore.stored)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun login_withPastExpiration_providesNoToken() = runTest {
        server.enqueue(
            jsonResponse(authResponseJson(expiresAtUtc = "2000-01-01T00:00:00Z"))
        )

        val result = AuthSession.login(api, "a@b.com", "senha123")

        assertTrue(result is ApiResult.Success)
        assertTrue(AuthSession.isLoggedIn)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun login_whenPersistenceFails_staysLoggedInInMemory() = runTest {
        server.enqueue(jsonResponse(authResponseJson()))
        tokenStore.failSave = true

        val result = AuthSession.login(api, "a@b.com", "senha123")

        assertTrue(result is ApiResult.Success)
        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-123", AuthSession.currentTokenOrNull())
    }

    @Test
    fun logout_clearsStoreAndState() = runTest {
        server.enqueue(jsonResponse(authResponseJson()))
        AuthSession.login(api, "a@b.com", "senha123")

        AuthSession.logout()

        assertFalse(AuthSession.isLoggedIn)
        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertNull(tokenStore.stored)
        assertEquals(1, tokenStore.clearCalls)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun invalidate_whenLoggedIn_emitsSessionExpired() = runTest {
        server.enqueue(jsonResponse(authResponseJson()))
        AuthSession.login(api, "a@b.com", "senha123")

        val event = CompletableDeferred<AuthEvent>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.events.collect { event.complete(it) }
        }

        AuthSession.invalidate()

        assertEquals(AuthEvent.SessionExpired, event.await())
        assertFalse(AuthSession.isLoggedIn)
        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
        assertNull(tokenStore.stored)

        job.cancel()
    }

    @Test
    fun invalidate_whenLoggedOut_doesNotEmit() = runTest {
        val event = CompletableDeferred<AuthEvent>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.events.collect { event.complete(it) }
        }

        AuthSession.invalidate()

        assertFalse(event.isCompleted)
        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)

        job.cancel()
    }

    @Test
    fun initialize_resetsStateToUnknown() = runTest {
        server.enqueue(jsonResponse(authResponseJson()))
        AuthSession.login(api, "a@b.com", "senha123")
        assertTrue(AuthSession.isLoggedIn)

        AuthSession.initialize(FakeTokenStore())

        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(AuthSession.currentTokenOrNull())
    }
}