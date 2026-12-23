package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthResult
import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.FakeListenApi
import com.paulolevill.listen.mobile.data.auth.FakeTokenStore
import com.paulolevill.listen.mobile.data.auth.MigrationAuthFailure
import com.paulolevill.listen.mobile.data.auth.MigrationOperationType
import com.paulolevill.listen.mobile.data.auth.MigrationSessionProvider
import com.paulolevill.listen.mobile.data.auth.testAuthResponse
import com.paulolevill.listen.mobile.data.auth.testUserProfile
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.MigrationApiClient
import com.paulolevill.listen.mobile.data.remote.migrationErrorResponse
import com.paulolevill.listen.mobile.data.remote.migrationJsonResponse
import com.paulolevill.listen.mobile.data.remote.migrationSummaryJson
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MigrationRemoteAuthIsolationTest {

    private lateinit var server: MockWebServer
    private lateinit var store: FakeTokenStore
    private lateinit var authApi: FakeListenApi
    private lateinit var provider: MigrationSessionProvider
    private lateinit var client: MigrationApiClient
    private lateinit var repository: MigrationRemotePlaylistRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = FakeTokenStore()
        authApi = FakeListenApi()
        AuthSession.initialize(store)
        provider = MigrationSessionProvider(nowMillis = { 100_000L })
        client = MigrationApiClient.create(
            gate = provider.gate,
            baseUrl = server.url("/").toString()
        )
        repository = MigrationRemotePlaylistRepository(
            MigrationRemotePlaylistSource(client)
        )
    }

    @After
    fun tearDown() {
        client.okHttpClient.dispatcher.executorService.shutdown()
        server.shutdown()
    }

    @Test
    fun contextFromAccountA_neverExecutesWithCredentialFromAccountB() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            login("jwt-secret-B", "user-B")
            server.enqueue(migrationJsonResponse(200, "[]"))

            val result = repository.getPlaylists(context)

            assertTrue(result is MigrationRemotePlaylistResult.AuthRejected)
            val rejected = result as MigrationRemotePlaylistResult.AuthRejected
            assertEquals(MigrationAuthFailure.SESSION_CHANGED, rejected.failure)
            assertEquals(0, server.requestCount)
            assertEquals("jwt-secret-B", AuthSession.currentTokenOrNull())
            assertFalse(result.toString().contains("jwt-secret-A"))
            assertFalse(result.toString().contains("jwt-secret-B"))
            assertFalse(result.toString().contains("Bearer"))
        }

    @Test
    fun sessionChangingInFlight_keepsOriginalCredentialAAndDoesNotRetry() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-1"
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
                    return migrationJsonResponse(
                        201,
                        migrationSummaryJson(name = "Viagem")
                    )
                }
            }
            val call = async(Dispatchers.IO) {
                repository.createPlaylist(context, "Viagem")
            }

            try {
                assertTrue(requestReceived.await(5, TimeUnit.SECONDS))
                login("jwt-secret-B", "user-B")
                assertEquals("jwt-secret-B", AuthSession.currentTokenOrNull())
            } finally {
                releaseResponse.countDown()
            }

            val result = call.await()

            assertTrue(result is MigrationRemotePlaylistResult.Success)
            assertEquals(1, requestCount.get())
            assertEquals(listOf("Bearer jwt-secret-A"), headers.toList())
            assertTrue(AuthSession.isLoggedIn)
            assertEquals("jwt-secret-B", AuthSession.currentTokenOrNull())
            assertEquals("jwt-secret-B", store.stored?.token)
            assertEquals(0, store.clearCalls)
        }

    @Test
    fun migration401_doesNotInvalidateNormalSessionOrNormalClient() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            server.enqueue(migrationErrorResponse(401, "Sessão expirada."))

            val result = repository.getPlaylists(context)

            assertTrue(result is MigrationRemotePlaylistResult.Unauthorized)
            val rejectedRequest = server.takeRequest()
            assertEquals(
                "Bearer jwt-secret-A",
                rejectedRequest.getHeader("Authorization")
            )
            assertTrue(AuthSession.isLoggedIn)
            assertEquals("jwt-secret-A", AuthSession.currentTokenOrNull())
            assertEquals("jwt-secret-A", store.stored?.token)
            assertEquals(0, store.clearCalls)

            server.enqueue(migrationJsonResponse(200, "[]"))
            val normalApi = ApiClient.createApi(server.url("/").toString())
            val normalResult = normalApi.getPlaylists()

            assertTrue(normalResult.isEmpty())
            val normalRequest = server.takeRequest()
            assertEquals("/api/playlists", normalRequest.path)
            assertEquals(
                "Bearer jwt-secret-A",
                normalRequest.getHeader("Authorization")
            )
            assertEquals(2, server.requestCount)
            assertEquals(0, store.clearCalls)
        }

    @Test
    fun sameContextCannotShareSingleUseAuthorizationAcrossCalls() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            server.enqueue(migrationJsonResponse(200, "[]"))
            server.enqueue(migrationJsonResponse(200, "[]"))

            val first = repository.getPlaylists(context)
            val second = repository.getPlaylists(context)

            assertTrue(first is MigrationRemotePlaylistResult.Success)
            assertTrue(second is MigrationRemotePlaylistResult.AuthRejected)
            assertEquals(
                MigrationAuthFailure.CONTEXT_ALREADY_USED,
                (second as MigrationRemotePlaylistResult.AuthRejected).failure
            )
            assertEquals(1, server.requestCount)
        }

    @Test
    fun distinctOperationsGetDistinctAuthorizationsForSameAccount() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val createContext = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-1"
            )
            val fetchContext = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            server.enqueue(
                migrationJsonResponse(
                    201,
                    migrationSummaryJson(name = "Viagem")
                )
            )
            server.enqueue(migrationJsonResponse(200, "[]"))

            val created = repository.createPlaylist(createContext, "Viagem")
            val listed = repository.getPlaylists(fetchContext)

            assertTrue(created is MigrationRemotePlaylistResult.Success)
            assertTrue(listed is MigrationRemotePlaylistResult.Success)
            assertEquals(2, server.requestCount)
            val first = server.takeRequest()
            val second = server.takeRequest()
            assertEquals("Bearer jwt-secret-A", first.getHeader("Authorization"))
            assertEquals("Bearer jwt-secret-A", second.getHeader("Authorization"))
        }

    private suspend fun login(token: String, userId: String) {
        authApi.loginResponse = testAuthResponse(
            token = token,
            user = testUserProfile().copy(id = userId)
        )
        assertTrue(
            AuthSession.login(authApi, "a@b.com", "senha123") is
                AuthResult.Success
        )
    }
}
