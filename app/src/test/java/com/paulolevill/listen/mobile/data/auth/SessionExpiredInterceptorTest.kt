package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ListenApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockWebServer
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
}