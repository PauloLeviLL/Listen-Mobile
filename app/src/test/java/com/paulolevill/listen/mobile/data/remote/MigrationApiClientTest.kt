package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.auth.AuthInterceptor
import com.paulolevill.listen.mobile.data.auth.AuthResult
import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.FakeListenApi
import com.paulolevill.listen.mobile.data.auth.FakeTokenStore
import com.paulolevill.listen.mobile.data.auth.MigrationAuthContext
import com.paulolevill.listen.mobile.data.auth.MigrationAuthException
import com.paulolevill.listen.mobile.data.auth.MigrationAuthFailure
import com.paulolevill.listen.mobile.data.auth.MigrationAuthInterceptor
import com.paulolevill.listen.mobile.data.auth.MigrationOperationType
import com.paulolevill.listen.mobile.data.auth.MigrationSessionProvider
import com.paulolevill.listen.mobile.data.auth.SessionExpiredInterceptor
import com.paulolevill.listen.mobile.data.auth.testAuthResponse
import com.paulolevill.listen.mobile.data.auth.testUserProfile
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.http.GET
import retrofit2.http.Tag

class MigrationApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var store: FakeTokenStore
    private lateinit var api: FakeListenApi
    private var nowMillis = 500_000L
    private lateinit var provider: MigrationSessionProvider
    private val createdClients = mutableListOf<MigrationApiClient>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = FakeTokenStore()
        api = FakeListenApi()
        AuthSession.initialize(store)
        nowMillis = 500_000L
        provider = MigrationSessionProvider(nowMillis = { nowMillis })
    }

    @After
    fun tearDown() {
        createdClients.forEach {
            it.okHttpClient.dispatcher.executorService.shutdown()
        }
        createdClients.clear()
        server.shutdown()
    }

    @Test
    fun dedicatedClient_usesOwnOkHttpAndOnlyMigrationInterceptor() {
        val client = newClient()

        assertEquals(1, client.okHttpClient.interceptors.size)
        assertTrue(
            client.okHttpClient.interceptors.single() is MigrationAuthInterceptor
        )
        assertTrue(client.okHttpClient.networkInterceptors.isEmpty())
        assertFalse(
            client.okHttpClient.interceptors.any {
                it is AuthInterceptor || it is SessionExpiredInterceptor
            }
        )
        assertSame(Authenticator.NONE, client.okHttpClient.authenticator)
        assertFalse(client.okHttpClient.retryOnConnectionFailure)
        assertEquals(30_000, client.okHttpClient.connectTimeoutMillis)
        assertEquals(30_000, client.okHttpClient.readTimeoutMillis)
        assertEquals(30_000, client.okHttpClient.writeTimeoutMillis)
        assertEquals(
            server.url("/").toString(),
            client.retrofit.baseUrl().toString()
        )
    }

    @Test
    fun migrationRequest_usesCapturedTokenThroughDedicatedClient() = runBlocking {
        login("jwt-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        server.enqueue(emptyListResponse())
        val service = newClient().createApi(MigrationTestApi::class.java)

        assertTrue(service.getPlaylists(context).isEmpty())

        val recorded = server.takeRequest()
        assertEquals("/api/playlists", recorded.path)
        assertEquals("Bearer jwt-A", recorded.getHeader("Authorization"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun sessionChangedBeforeRequest_isRejectedAndNeverUsesNewSession() = runBlocking {
        login("jwt-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        login("jwt-B", "user-B")
        server.enqueue(emptyListResponse())
        val service = newClient().createApi(MigrationTestApi::class.java)

        var caught: Throwable? = null
        try {
            service.getPlaylists(context)
        } catch (error: Throwable) {
            caught = error
        }

        assertTrue(caught is MigrationAuthException)
        assertEquals(
            MigrationAuthFailure.SESSION_CHANGED,
            (caught as MigrationAuthException).failure
        )
        assertEquals(0, server.requestCount)
        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-B", AuthSession.currentTokenOrNull())
    }

    @Test
    fun unauthorizedResponse_doesNotTriggerSessionExpiredInterceptor() = runBlocking {
        login("jwt-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        server.enqueue(error401Response())
        val service = newClient().createApi(MigrationTestApi::class.java)

        var caught: Throwable? = null
        try {
            service.getPlaylists(context)
        } catch (error: Throwable) {
            caught = error
        }

        assertTrue(caught is HttpException)
        assertEquals(401, (caught as HttpException).code())
        assertTrue(AuthSession.isLoggedIn)
        assertEquals("jwt-A", AuthSession.currentTokenOrNull())
        assertEquals("jwt-A", store.stored?.token)
        assertEquals(0, store.clearCalls)
        val recorded = server.takeRequest()
        assertEquals("Bearer jwt-A", recorded.getHeader("Authorization"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun sessionChangedWhileInFlight_keepsOriginalCredentialAndDoesNotRetry() =
        runBlocking {
            login("jwt-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            val requestReceived = CountDownLatch(1)
            val releaseResponse = CountDownLatch(1)
            val requestCount = AtomicInteger()
            val headers = Collections.synchronizedList(mutableListOf<String?>())
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requestCount.incrementAndGet()
                    headers.add(request.getHeader("Authorization"))
                    requestReceived.countDown()
                    releaseResponse.await(5, TimeUnit.SECONDS)
                    return error401Response()
                }
            }
            val service = newClient().createApi(MigrationTestApi::class.java)
            val call = async(Dispatchers.IO) {
                try {
                    service.getPlaylists(context)
                    null
                } catch (error: Throwable) {
                    error
                }
            }

            try {
                assertTrue(requestReceived.await(5, TimeUnit.SECONDS))
                login("jwt-B", "user-B")
                assertEquals("jwt-B", AuthSession.currentTokenOrNull())
            } finally {
                releaseResponse.countDown()
            }

            val outcome = call.await()
            assertTrue(outcome is HttpException)
            assertEquals(401, (outcome as HttpException).code())
            assertEquals(1, requestCount.get())
            assertEquals(listOf("Bearer jwt-A"), headers.toList())
            assertTrue(AuthSession.isLoggedIn)
            assertEquals("jwt-B", AuthSession.currentTokenOrNull())
            assertEquals("jwt-B", store.stored?.token)
            assertEquals(0, store.clearCalls)
        }

    @Test
    fun normalApiClient_remainsIndependentAndFunctional() = runBlocking {
        login("jwt-global", "user-A")
        newClient()
        server.enqueue(emptyListResponse())
        val normalApi = ApiClient.createApi(server.url("/").toString())

        assertTrue(normalApi.getPlaylists().isEmpty())

        val recorded = server.takeRequest()
        assertEquals("/api/playlists", recorded.path)
        assertEquals("Bearer jwt-global", recorded.getHeader("Authorization"))
    }

    private fun newClient(): MigrationApiClient =
        MigrationApiClient.create(
            gate = provider.gate,
            baseUrl = server.url("/").toString()
        ).also { createdClients += it }

    private suspend fun login(token: String, userId: String) {
        api.loginResponse = testAuthResponse(
            token = token,
            user = testUserProfile().copy(id = userId)
        )
        assertTrue(
            AuthSession.login(api, "a@b.com", "senha123") is AuthResult.Success
        )
    }

    private fun emptyListResponse(): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody("[]")

    private fun error401Response(): MockResponse = MockResponse()
        .setResponseCode(401)
        .setHeader("Content-Type", "application/json")
        .setBody("""{"message":"Sessão expirada."}""")

    private interface MigrationTestApi {

        @GET("api/playlists")
        suspend fun getPlaylists(
            @Tag context: MigrationAuthContext
        ): List<PlaylistSummaryResponse>
    }
}
