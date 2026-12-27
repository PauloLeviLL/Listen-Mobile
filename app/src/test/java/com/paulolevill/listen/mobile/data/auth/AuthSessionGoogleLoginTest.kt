package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.ListenApi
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

class AuthSessionGoogleLoginTest {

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
    fun googleLogin_success_postsIdTokenPersistsSessionAndPublishesLoggedIn() = runTest {
        server.enqueue(jsonResponse(authResponseJson(token = "google-jwt")))

        val result = AuthSession.googleLogin(api, "google-id-token")

        assertTrue(result is AuthResult.Success)
        val success = result as AuthResult.Success
        assertEquals(SessionPersistence.PERSISTED, success.persistence)
        assertEquals("paulo", success.user.username)

        val session = tokenStore.stored
        assertNotNull(session)
        assertEquals("google-jwt", session!!.token)
        assertEquals(
            Instant.parse("2099-01-15T10:30:00Z").toEpochMilli(),
            session.expiresAtUtc
        )
        assertEquals(1, tokenStore.saveCalls)

        assertTrue(AuthSession.isLoggedIn)
        assertEquals("google-jwt", AuthSession.currentTokenOrNull())

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/auth/google", request.path)
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"idToken\":\"google-id-token\""))
        assertFalse(body.contains("email"))
    }

    @Test
    fun googleLogin_httpError_returnsApiMessageAndKeepsLoggedOut() = runTest {
        server.enqueue(
            errorResponse(400, "Token do Google inválido ou expirado.")
        )

        val result = AuthSession.googleLogin(api, "expired-token")

        assertTrue(result is AuthResult.RequestFailure)
        val error = (result as AuthResult.RequestFailure).error
        assertTrue(error is ApiResult.HttpError)
        error as ApiResult.HttpError
        assertEquals(400, error.code)
        assertEquals("Token do Google inválido ou expirado.", error.apiMessage)

        assertFalse(AuthSession.isLoggedIn)
        assertNull(tokenStore.stored)
        assertNull(AuthSession.currentTokenOrNull())
    }

    @Test
    fun googleLogin_networkFailure_returnsNetworkErrorAndKeepsLoggedOut() = runTest {
        server.shutdown()

        val result = AuthSession.googleLogin(api, "google-id-token")

        assertTrue(result is AuthResult.RequestFailure)
        assertTrue((result as AuthResult.RequestFailure).error is ApiResult.NetworkError)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(tokenStore.stored)
    }

    @Test
    fun googleLogin_invalidExpiration_returnsInvalidResponse() = runTest {
        server.enqueue(
            jsonResponse(authResponseJson(expiresAtUtc = "not-a-date"))
        )

        val result = AuthSession.googleLogin(api, "google-id-token")

        assertTrue(result is AuthResult.RequestFailure)
        assertTrue((result as AuthResult.RequestFailure).error is ApiResult.InvalidResponse)
        assertFalse(AuthSession.isLoggedIn)
        assertNull(tokenStore.stored)
    }

    @Test
    fun googleLogin_blankToken_rejectsWithoutRequest() = runTest {
        val result = AuthSession.googleLogin(api, "   ")

        assertTrue(result is AuthResult.RequestFailure)
        assertTrue((result as AuthResult.RequestFailure).error is ApiResult.InvalidResponse)
        assertEquals(0, server.requestCount)
        assertNull(tokenStore.stored)
    }

    @Test
    fun googleLogin_persistsSessionAndRestoresAfterInitialize() = runTest {
        server.enqueue(jsonResponse(authResponseJson(token = "google-jwt")))

        val result = AuthSession.googleLogin(api, "google-id-token")
        assertTrue(result is AuthResult.Success)

        val session = tokenStore.stored!!
        assertEquals("google-jwt", session.token)

        val restoredStore = FakeTokenStore(session)
        AuthSession.initialize(restoredStore)
        AuthSession.restoreAwaiting()

        assertTrue(AuthSession.isLoggedIn)
        assertEquals("google-jwt", AuthSession.currentTokenOrNull())

        val state = AuthSession.state.value
        assertTrue(state is AuthUiState.LoggedIn)
        assertEquals("paulo", (state as AuthUiState.LoggedIn).user.username)
    }
}