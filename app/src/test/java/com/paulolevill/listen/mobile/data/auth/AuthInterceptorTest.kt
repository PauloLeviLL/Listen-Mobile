package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ListenApi
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class AuthInterceptorTest {

    private lateinit var authServer: MockWebServer
    private lateinit var apiServer: MockWebServer
    private lateinit var api: ListenApi

    @Before
    fun setUp() {
        authServer = MockWebServer()
        authServer.start()

        apiServer = MockWebServer()
        apiServer.start()

        api = ApiClient.createApi(authServer.url("/").toString())

        AuthSession.initialize(FakeTokenStore())
    }

    @After
    fun tearDown() {
        authServer.shutdown()
        apiServer.shutdown()
    }

    @Test
    fun attachesBearerHeader_whenSessionIsValid() = runTest {
        authServer.enqueue(jsonResponse(authResponseJson(token = "jwt-123")))
        AuthSession.login(api, "a@b.com", "senha123")

        apiServer.enqueue(MockResponse().setBody("{}"))

        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor())
            .build()

        try {
            client.newCall(
                Request.Builder().url(apiServer.url("/api/playlists")).build()
            ).execute()

            val request = apiServer.takeRequest()
            assertEquals("Bearer jwt-123", request.getHeader("Authorization"))
        } finally {
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun doesNotAttachHeader_whenNoSession() = runTest {
        apiServer.enqueue(MockResponse().setBody("{}"))

        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor())
            .build()

        try {
            client.newCall(
                Request.Builder().url(apiServer.url("/api/playlists")).build()
            ).execute()

            val request = apiServer.takeRequest()
            assertNull(request.getHeader("Authorization"))
        } finally {
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun doesNotAttachHeader_whenSessionExpired() = runTest {
        authServer.enqueue(
            jsonResponse(authResponseJson(expiresAtUtc = "2000-01-01T00:00:00Z"))
        )
        AuthSession.login(api, "a@b.com", "senha123")

        apiServer.enqueue(MockResponse().setBody("{}"))

        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor())
            .build()

        try {
            client.newCall(
                Request.Builder().url(apiServer.url("/api/playlists")).build()
            ).execute()

            val request = apiServer.takeRequest()
            assertNull(request.getHeader("Authorization"))
        } finally {
            client.dispatcher.executorService.shutdown()
        }
    }
}