package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.ListenApi
import com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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

        assertTrue(result is AuthResult.Success)
        val success = result as AuthResult.Success
        assertEquals(SessionPersistence.PERSISTED, success.persistence)
        assertEquals("paulo", success.user.username)
        assertEquals("Paulo Levi", success.user.name)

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

        assertTrue(result is AuthResult.RequestFailure)
        val error = (result as AuthResult.RequestFailure).error
        assertTrue(error is ApiResult.HttpError)
        error as ApiResult.HttpError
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

        assertTrue(result is AuthResult.RequestFailure)
        assertTrue((result as AuthResult.RequestFailure).error is ApiResult.NetworkError)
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

        assertTrue(result is AuthResult.Success)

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

        assertTrue(result is AuthResult.RequestFailure)
        val error = (result as AuthResult.RequestFailure).error
        assertTrue(error is ApiResult.HttpError)
        error as ApiResult.HttpError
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

        assertTrue(result is AuthResult.RequestFailure)
        assertTrue((result as AuthResult.RequestFailure).error is ApiResult.InvalidResponse)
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

        assertTrue(result is AuthResult.Success)
        assertTrue(AuthSession.isLoggedIn)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun login_whenPersistenceFails_publishesMemoryOnlyAndEmitsEvent() = runTest {
        server.enqueue(jsonResponse(authResponseJson()))
        tokenStore.failSave = true

        var stateWhenEventReceived: AuthUiState? = null
        val event = CompletableDeferred<AuthEvent>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.events.collect { received ->
                stateWhenEventReceived = AuthSession.state.value
                event.complete(received)
            }
        }

        try {
            val result = AuthSession.login(api, "a@b.com", "senha123")

            assertTrue(result is AuthResult.Success)
            val success = result as AuthResult.Success
            assertEquals(SessionPersistence.MEMORY_ONLY, success.persistence)
            assertTrue(AuthSession.isLoggedIn)
            assertEquals("jwt-123", AuthSession.currentTokenOrNull())

            assertEquals(AuthEvent.SessionNotPersisted, event.await())
            assertTrue(stateWhenEventReceived is AuthUiState.LoggedIn)
            assertEquals(1, tokenStore.clearCalls)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun login_whenSaveAndClearFail_returnsPersistenceFailureWithoutPublishing() = runTest {
        server.enqueue(jsonResponse(authResponseJson()))
        tokenStore.failSave = true
        tokenStore.clearResult = RemovalResult.FAILED

        val result = AuthSession.login(api, "a@b.com", "senha123")

        assertEquals(AuthResult.PersistenceFailure, result)
        assertFalse(AuthSession.isLoggedIn)
        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        assertNull(AuthSession.currentTokenOrNull())
        assertEquals(1, tokenStore.clearCalls)
    }

    @Test
    fun login_whenSaveFailsAndClearIndeterminate_returnsPersistenceFailure() = runTest {
        server.enqueue(jsonResponse(authResponseJson()))
        tokenStore.failSave = true
        tokenStore.clearResult = RemovalResult.INDETERMINATE

        val result = AuthSession.login(api, "a@b.com", "senha123")

        assertEquals(AuthResult.PersistenceFailure, result)
        assertFalse(AuthSession.isLoggedIn)
        assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun cancelRunningLogin_doesNotInterruptPersistenceOrPublication() = runTest {
        val fakeApi = FakeListenApi()
        val saveStarted = CountDownLatch(1)
        val releaseSave = CountDownLatch(1)
        tokenStore.onSave = {
            saveStarted.countDown()
            releaseSave.await(5, TimeUnit.SECONDS)
        }

        val loginJob = launch(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.login(fakeApi, "a@b.com", "senha123")
        }
        try {
            assertTrue(saveStarted.await(5, TimeUnit.SECONDS))
            loginJob.cancelAndJoin()
            assertEquals(AuthUiState.Unknown, AuthSession.state.value)
        } finally {
            releaseSave.countDown()
        }

        // invalidate() enfileira após a persistência: se ela publicou
        // LoggedIn apesar do cancelamento, o SessionExpired é emitido.
        AuthSession.invalidate("Bearer jwt-123")

        assertEquals(1, tokenStore.saveCalls)
        assertEquals(1, tokenStore.clearCalls)
        assertFalse(AuthSession.isLoggedIn)
        assertEquals(
            AuthEvent.SessionExpired,
            withTimeout(5_000) {
                AuthSession.events.first()
            }
        )
    }

    @Test
    fun cancelQueuedLogin_doesNotTouchStoreOrPublish() = runTest {
        val fakeApi = FakeListenApi()
        tokenStore.save(
            StoredAuthSession(
                token = "jwt-old",
                expiresAtUtc = Long.MAX_VALUE / 2,
                user = UserProfileResponse(
                    id = "user-1",
                    username = "paulo",
                    name = "Paulo Levi",
                    email = "paulo@listen.com",
                    hasPassword = true
                )
            )
        )
        val savesBefore = tokenStore.saveCalls
        val loadStarted = CountDownLatch(1)
        val releaseLoad = CountDownLatch(1)
        tokenStore.onLoad = {
            loadStarted.countDown()
            releaseLoad.await(5, TimeUnit.SECONDS)
        }

        val restore = launch(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.restoreAwaiting()
        }
        assertTrue(loadStarted.await(5, TimeUnit.SECONDS))

        val loginJob = launch(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.login(fakeApi, "a@b.com", "senha123")
        }
        loginJob.cancelAndJoin()

        releaseLoad.countDown()
        restore.join()

        assertEquals(savesBefore, tokenStore.saveCalls)
        assertEquals("jwt-old", AuthSession.currentTokenOrNull())
        assertTrue(AuthSession.state.value is AuthUiState.LoggedIn)
    }

    @Test
    fun unexpectedClearException_propagatesOnLogoutAndWorkerSurvives() = runTest {
        val fakeApi = FakeListenApi()
        assertTrue(AuthSession.login(fakeApi, "a@b.com", "senha123") is AuthResult.Success)
        tokenStore.clearFailure = IllegalStateException("clear exploded")

        var caught: Throwable? = null
        try {
            AuthSession.logoutAwaiting()
        } catch (error: Throwable) {
            caught = error
        }

        assertTrue(caught is IllegalStateException)
        assertTrue(AuthSession.isLoggedIn)

        tokenStore.clearFailure = null
        AuthSession.logoutAwaiting()
        assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
    }

    @Test
    fun logout_clearsStoreAndState() = runTest {
        server.enqueue(jsonResponse(authResponseJson()))
        AuthSession.login(api, "a@b.com", "senha123")

        AuthSession.logoutAwaiting()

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

        try {
            AuthSession.invalidate("Bearer jwt-123")

            assertEquals(AuthEvent.SessionExpired, event.await())
            assertFalse(AuthSession.isLoggedIn)
            assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
            assertNull(tokenStore.stored)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun invalidate_whenLoggedOut_doesNotEmit() = runTest {
        AuthSession.restoreAwaiting()
        val event = CompletableDeferred<AuthEvent>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.events.collect { event.complete(it) }
        }

        try {
            AuthSession.invalidate("Bearer jwt-123")

            assertFalse(event.isCompleted)
            assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
            assertEquals(0, tokenStore.clearCalls)
        } finally {
            job.cancel()
        }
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
