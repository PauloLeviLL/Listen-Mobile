package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.FakeListenApi
import com.paulolevill.listen.mobile.data.auth.FakeTokenStore
import com.paulolevill.listen.mobile.data.auth.MigrationAuthFailure
import com.paulolevill.listen.mobile.data.auth.MigrationOperationType
import com.paulolevill.listen.mobile.data.auth.MigrationSessionProvider
import com.paulolevill.listen.mobile.data.remote.MigrationApiClient
import com.paulolevill.listen.mobile.data.remote.migrationDetailJson
import com.paulolevill.listen.mobile.data.remote.migrationErrorResponse
import com.paulolevill.listen.mobile.data.remote.migrationJsonResponse
import com.paulolevill.listen.mobile.data.remote.migrationSummaryJson
import java.net.SocketTimeoutException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MigrationRemotePlaylistRepositoryTest {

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
    fun getPlaylists_delegatesOncePreservingContextAndIdentity() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            server.enqueue(migrationJsonResponse(200, "[]"))

            val result = repository.getPlaylists(context)

            assertTrue(result is MigrationRemotePlaylistResult.Success)
            assertTrue(
                (result as MigrationRemotePlaylistResult.Success).data.isEmpty()
            )
            assertFalse(result.toString().contains("jwt-secret-A"))
            assertFalse(result.toString().contains("Bearer"))
            val recorded = server.takeRequest()
            assertEquals("GET", recorded.method)
            assertEquals("/api/playlists", recorded.path)
            assertEquals("Bearer jwt-secret-A", recorded.getHeader("Authorization"))
        }

    @Test
    fun createPlaylist_validatesBlankNameWithoutRequest() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )
        server.enqueue(migrationJsonResponse(201, migrationSummaryJson()))

        val blank = repository.createPlaylist(context, "   ")

        assertTrue(blank is MigrationRemotePlaylistResult.InvalidInput)
        assertEquals(
            "Informe um nome para a playlist.",
            (blank as MigrationRemotePlaylistResult.InvalidInput).message
        )
        assertEquals(0, server.requestCount)
    }

    @Test
    fun createPlaylist_trimsNameAndDelegatesOnce() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )
        server.enqueue(
            migrationJsonResponse(201, migrationSummaryJson(name = "Nova"))
        )

        val result = repository.createPlaylist(context, "  Nova  ")

        assertTrue(result is MigrationRemotePlaylistResult.Success)
        assertEquals(
            "Nova",
            (result as MigrationRemotePlaylistResult.Success).data.name
        )
        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/api/playlists", recorded.path)
        assertEquals("Bearer jwt-secret-A", recorded.getHeader("Authorization"))
        val body = recorded.body.readUtf8()
        assertTrue(body.contains("\"name\":\"Nova\""))
        assertTrue(body.contains("\"isPublic\":false"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun getPlaylistDetail_rejectsBlankIdWithoutRequest() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.GET_PLAYLIST_DETAIL,
            "user-A"
        )
        server.enqueue(migrationJsonResponse(200, "{}"))

        val result = repository.getPlaylistDetail(context, "  ")

        assertTrue(result is MigrationRemotePlaylistResult.InvalidInput)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun repositoryRejectsContextWhoseOperationTypeDoesNotMatch() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val fetchContext = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            val createContext = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-1"
            )
            server.enqueue(migrationJsonResponse(200, "[]"))
            server.enqueue(
                migrationJsonResponse(201, migrationSummaryJson())
            )
            server.enqueue(
                migrationJsonResponse(200, migrationDetailJson())
            )

            val wrongCreate = repository.createPlaylist(fetchContext, "Nova")
            val wrongList = repository.getPlaylists(createContext)
            val wrongDetail = repository.getPlaylistDetail(createContext, "p1")
            val wrongDetailFromFetch =
                repository.getPlaylistDetail(fetchContext, "p1")

            listOf(wrongCreate, wrongList, wrongDetail, wrongDetailFromFetch)
                .forEach { result ->
                    assertTrue(
                        result is MigrationRemotePlaylistResult.AuthRejected
                    )
                    assertEquals(
                        MigrationAuthFailure.INVALID_CONTEXT,
                        (result as MigrationRemotePlaylistResult.AuthRejected)
                            .failure
                    )
                }
            assertEquals(0, server.requestCount)
        }

    @Test
    fun repositoryPreservesAuthenticationFailuresWithoutRequest() =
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
            assertEquals(
                MigrationAuthFailure.SESSION_CHANGED,
                (result as MigrationRemotePlaylistResult.AuthRejected).failure
            )
            assertEquals(0, server.requestCount)
            assertEquals("jwt-secret-B", AuthSession.currentTokenOrNull())
            assertFalse(result.toString().contains("jwt-secret-A"))
            assertFalse(result.toString().contains("jwt-secret-B"))
        }

    @Test
    fun writeHttp5xx_isAmbiguousAndNeverRetriedAutomatically() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )
        server.enqueue(migrationErrorResponse(500, "Erro interno."))

        val result = repository.createPlaylist(context, "Nova")

        assertTrue(result is MigrationRemotePlaylistResult.Ambiguous)
        val ambiguous = result as MigrationRemotePlaylistResult.Ambiguous
        assertEquals(MigrationAmbiguousCause.SERVER_ERROR, ambiguous.cause)
        assertEquals(500, ambiguous.statusCode)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun writeTransportTimeout_isAmbiguousAndDelegatedOnlyOnce() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val fakeApi = FakeMigrationListenApi().apply {
                createPlaylistHandler = { _, _ ->
                    throw SocketTimeoutException("read timed out")
                }
            }
            val fakeRepository = MigrationRemotePlaylistRepository(
                MigrationRemotePlaylistSource(fakeApi)
            )
            val context = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-1"
            )

            val result = fakeRepository.createPlaylist(context, "Nova")

            assertTrue(result is MigrationRemotePlaylistResult.Ambiguous)
            val ambiguous = result as MigrationRemotePlaylistResult.Ambiguous
            assertEquals(MigrationAmbiguousCause.TIMEOUT, ambiguous.cause)
            assertNull(ambiguous.statusCode)
            assertEquals(1, fakeApi.createPlaylistCalls)
        }

    @Test
    fun repositoryPreservesAuthorizationErrorFromMigrationWrite() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-1"
            )
            server.enqueue(migrationErrorResponse(401, "Credencial inválida."))

            val result = repository.createPlaylist(context, "Nova")

            assertTrue(result is MigrationRemotePlaylistResult.Unauthorized)
            val unauthorized =
                result as MigrationRemotePlaylistResult.Unauthorized
            assertEquals(401, unauthorized.statusCode)
            assertEquals("Credencial inválida.", unauthorized.message)
            assertEquals(1, server.requestCount)
            assertTrue(AuthSession.isLoggedIn)
        }

    private suspend fun login(token: String, userId: String) {
        loginForMigration(authApi, token, userId)
    }
}
