package com.paulolevill.listen.mobile.data.auth

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MigrationAuthInterceptorTest {

    private lateinit var server: MockWebServer
    private lateinit var store: FakeTokenStore
    private lateinit var api: FakeListenApi
    private var nowMillis = 100_000L
    private lateinit var provider: MigrationSessionProvider

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = FakeTokenStore()
        api = FakeListenApi()
        AuthSession.initialize(store)
        nowMillis = 100_000L
        provider = MigrationSessionProvider(nowMillis = { nowMillis })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun requestWithoutContextTag_isRejectedBeforeNetwork() = runTest {
        login("jwt-secret-A", "user-A")
        server.enqueue(okResponse())
        val client = newClient(provider)
        try {
            val failure = executeRejected(client, request())
            assertEquals(MigrationAuthFailure.MISSING_CONTEXT, failure.failure)
            assertEquals(0, server.requestCount)
            assertFalse(failure.message.orEmpty().contains("jwt-secret-A"))
        } finally {
            shutdownClient(client)
        }
    }

    @Test
    fun requestWithWrongTagType_isRejectedBeforeNetwork() = runTest {
        login("jwt-secret-A", "user-A")
        server.enqueue(okResponse())
        val client = newClient(provider)
        val request = Request.Builder()
            .url(server.url("/api/playlists"))
            .tag(String::class.java, "contexto-errado")
            .build()
        try {
            val failure = executeRejected(client, request)
            assertEquals(MigrationAuthFailure.MISSING_CONTEXT, failure.failure)
            assertEquals(0, server.requestCount)
        } finally {
            shutdownClient(client)
        }
    }

    @Test
    fun invalidContextFromAnotherProvider_isRejectedBeforeNetwork() = runTest {
        login("jwt-secret-A", "user-A")
        val otherProvider = MigrationSessionProvider(
            nowMillis = { nowMillis },
            nonceGenerator = { "foreign-nonce" }
        )
        val foreignContext = otherProvider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )
        server.enqueue(okResponse())
        val client = newClient(provider)
        try {
            val failure = executeRejected(
                client,
                request(context = foreignContext)
            )
            assertEquals(MigrationAuthFailure.INVALID_CONTEXT, failure.failure)
            assertEquals(0, server.requestCount)
            assertFalse(failure.message.orEmpty().contains("jwt-secret-A"))
        } finally {
            shutdownClient(client)
        }
    }

    @Test
    fun expiredContext_isRejectedBeforeNetwork() = runTest {
        nowMillis = 200_000L
        val shortProvider = MigrationSessionProvider(
            nowMillis = { nowMillis },
            contextTtlMillis = 500L
        )
        login("jwt-secret-A", "user-A")
        val context = shortProvider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        nowMillis += 501L
        server.enqueue(okResponse())
        val client = newClient(shortProvider)
        try {
            val failure = executeRejected(client, request(context = context))
            assertEquals(MigrationAuthFailure.CONTEXT_EXPIRED, failure.failure)
            assertEquals(0, server.requestCount)
        } finally {
            shutdownClient(client)
        }
    }

    @Test
    fun sessionChangedBeforeInterceptor_doesNotFallbackToNewGlobalToken() = runTest {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        login("jwt-secret-B", "user-B")
        server.enqueue(okResponse())
        val client = newClient(provider)
        try {
            val failure = executeRejected(client, request(context = context))
            assertEquals(MigrationAuthFailure.SESSION_CHANGED, failure.failure)
            assertEquals(0, server.requestCount)
            assertTrue(AuthSession.isLoggedIn)
            assertEquals("jwt-secret-B", AuthSession.currentTokenOrNull())
            assertFalse(failure.message.orEmpty().contains("jwt-secret-B"))
        } finally {
            shutdownClient(client)
        }
    }

    @Test
    fun validContext_appliesOriginalTokenAfterAuthorizationReplacingAnyHeader() = runTest {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )
        server.enqueue(okResponse())
        val client = newClient(provider)
        try {
            val response = client.newCall(
                request(
                    context = context,
                    existingAuthorization = "Bearer stale-token"
                )
            ).execute()
            response.use {
                assertEquals(200, it.code)
            }

            val recorded = server.takeRequest()
            assertEquals("Bearer jwt-secret-A", recorded.getHeader("Authorization"))
            assertEquals(1, server.requestCount)
            assertFalse(context.toString().contains("jwt-secret-A"))
            assertFalse(context.snapshot.toString().contains("jwt-secret-A"))
        } finally {
            shutdownClient(client)
        }
    }

    @Test
    fun sameContextCannotAuthorizeSecondDispatch() = runTest {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        server.enqueue(okResponse())
        server.enqueue(okResponse())
        val client = newClient(provider)
        try {
            client.newCall(request(context = context)).execute().use {
                assertEquals(200, it.code)
            }
            assertEquals(1, server.requestCount)

            val failure = executeRejected(client, request(context = context))
            assertEquals(
                MigrationAuthFailure.CONTEXT_ALREADY_USED,
                failure.failure
            )
            assertEquals(1, server.requestCount)
        } finally {
            shutdownClient(client)
        }
    }

    private fun newClient(provider: MigrationSessionProvider): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(MigrationAuthInterceptor(provider.gate))
            .build()

    private fun shutdownClient(client: OkHttpClient) {
        client.dispatcher.executorService.shutdown()
    }

    private fun request(
        context: MigrationAuthContext? = null,
        existingAuthorization: String? = null
    ): Request = Request.Builder()
        .url(server.url("/api/playlists"))
        .apply {
            if (context != null) {
                tag(MigrationAuthContext::class.java, context)
            }
            if (existingAuthorization != null) {
                header("Authorization", existingAuthorization)
            }
        }
        .build()

    private fun executeRejected(
        client: OkHttpClient,
        request: Request
    ): MigrationAuthException = assertThrows(MigrationAuthException::class.java) {
        client.newCall(request).execute().use { }
    }

    private fun okResponse(): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody("[]")

    private suspend fun login(token: String, userId: String) {
        api.loginResponse = testAuthResponse(
            token = token,
            user = testUserProfile().copy(id = userId)
        )
        assertTrue(
            AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success
        )
    }
}
