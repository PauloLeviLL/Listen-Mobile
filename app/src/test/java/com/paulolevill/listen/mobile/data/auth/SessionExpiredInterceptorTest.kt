package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ListenApi
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SessionExpiredInterceptorTest {

    private lateinit var authServer: MockWebServer
    private lateinit var apiServer: MockWebServer
    private lateinit var api: ListenApi
    private lateinit var tokenStore: FakeTokenStore

    @Before
    fun setUp() {
        authServer = MockWebServer()
        authServer.start()

        apiServer = MockWebServer()
        apiServer.start()

        api = ApiClient.createApi(authServer.url("/").toString())

        tokenStore = FakeTokenStore()
        AuthSession.initialize(tokenStore)
    }

    @After
    fun tearDown() {
        authServer.shutdown()
        apiServer.shutdown()
    }

    @Test
    fun invalidatesSession_whenProtectedRouteReturns401() = runTest {
        authServer.enqueue(jsonResponse(authResponseJson(token = "jwt-123")))
        AuthSession.login(api, "a@b.com", "senha123")
        assertTrue(AuthSession.isLoggedIn)

        apiServer.enqueue(errorResponse(401, "Sessão expirada."))

        val event = CompletableDeferred<AuthEvent>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            AuthSession.events.collect { event.complete(it) }
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor())
            .addInterceptor(SessionExpiredInterceptor())
            .build()

        try {
            client.newCall(
                Request.Builder().url(apiServer.url("/api/playlists")).build()
            ).execute()

            assertEquals(AuthEvent.SessionExpired, event.await())
            assertFalse(AuthSession.isLoggedIn)
            assertEquals(AuthUiState.LoggedOut, AuthSession.state.value)
            assertNull(tokenStore.stored)
        } finally {
            job.cancel()
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun doesNotInvalidate_whenAuthRouteReturns401() = runTest {
        authServer.enqueue(jsonResponse(authResponseJson(token = "jwt-123")))
        AuthSession.login(api, "a@b.com", "senha123")

        // Um 401 em /api/auth/* é credencial incorreta, não expiração.
        apiServer.enqueue(errorResponse(401, "E-mail ou senha inválidos."))

        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor())
            .addInterceptor(SessionExpiredInterceptor())
            .build()

        try {
            client.newCall(
                Request.Builder()
                    .url(apiServer.url("/api/auth/login"))
                    .post(
                        "{}".toRequestBody("application/json".toMediaType())
                    )
                    .build()
            ).execute()

            assertTrue(AuthSession.isLoggedIn)
            assertEquals(
                AuthUiState.LoggedIn(tokenStore.stored!!.user),
                AuthSession.state.value
            )
        } finally {
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun stale401FromOldTokenAfterNewSessionPublished_keepsNewSession() = runTest {
        authServer.enqueue(jsonResponse(authResponseJson(token = "jwt-A")))
        assertTrue(
            AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success
        )
        assertEquals("jwt-A", AuthSession.currentTokenOrNull())

        val requestReceived = CountDownLatch(1)
        val releaseResponse = CountDownLatch(1)
        apiServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requestReceived.countDown()
                releaseResponse.await(5, TimeUnit.SECONDS)
                return errorResponse(401, "Sessão expirada.")
            }
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor())
            .addInterceptor(SessionExpiredInterceptor())
            .build()
        val errors = AtomicReference<Throwable?>()
        val requestThread = Thread {
            try {
                client.newCall(
                    Request.Builder().url(apiServer.url("/api/playlists")).build()
                ).execute().close()
            } catch (error: Throwable) {
                errors.compareAndSet(null, error)
            }
        }

        try {
            requestThread.start()
            assertTrue(requestReceived.await(5, TimeUnit.SECONDS))

            // A requisição já saiu com jwt-A; uma sessão nova é publicada antes do 401.
            authServer.enqueue(jsonResponse(authResponseJson(token = "jwt-B")))
            assertTrue(
                AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success
            )
            assertEquals("jwt-B", AuthSession.currentTokenOrNull())
            val clearCallsBefore = tokenStore.clearCalls

            releaseResponse.countDown()
            requestThread.join(5_000)
            assertFalse(requestThread.isAlive)
            assertNull(errors.get())

            assertTrue(AuthSession.isLoggedIn)
            assertEquals("jwt-B", AuthSession.currentTokenOrNull())
            assertEquals("jwt-B", tokenStore.stored?.token)
            assertEquals(clearCallsBefore, tokenStore.clearCalls)
            assertEquals(
                AuthUiState.LoggedIn(tokenStore.stored!!.user),
                AuthSession.state.value
            )
            assertNull(
                withTimeoutOrNull(100) {
                    AuthSession.events.first()
                }
            )
        } finally {
            releaseResponse.countDown()
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun doesNotInvalidate_whenAuthorizationHeaderMissingOrMismatched() = runTest {
        authServer.enqueue(jsonResponse(authResponseJson(token = "jwt-123")))
        assertTrue(
            AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success
        )

        apiServer.enqueue(errorResponse(401, "Sessão expirada."))
        apiServer.enqueue(errorResponse(401, "Sessão expirada."))
        val client = OkHttpClient.Builder()
            .addInterceptor(SessionExpiredInterceptor())
            .build()

        try {
            // Header ausente.
            client.newCall(
                Request.Builder().url(apiServer.url("/api/playlists")).build()
            ).execute().close()
            assertTrue(AuthSession.isLoggedIn)
            assertEquals("jwt-123", AuthSession.currentTokenOrNull())
            assertEquals("jwt-123", tokenStore.stored?.token)
            assertEquals(0, tokenStore.clearCalls)

            // Header que não corresponde à credencial da sessão atual.
            client.newCall(
                Request.Builder()
                    .url(apiServer.url("/api/playlists"))
                    .header("Authorization", "Bearer outro-token")
                    .build()
            ).execute().close()
            assertTrue(AuthSession.isLoggedIn)
            assertEquals("jwt-123", AuthSession.currentTokenOrNull())
            assertEquals("jwt-123", tokenStore.stored?.token)
            assertEquals(0, tokenStore.clearCalls)
            assertNull(
                withTimeoutOrNull(100) {
                    AuthSession.events.first()
                }
            )
        } finally {
            client.dispatcher.executorService.shutdown()
        }
    }
}