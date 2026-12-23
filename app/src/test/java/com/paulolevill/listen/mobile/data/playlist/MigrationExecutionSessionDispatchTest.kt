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
import com.paulolevill.listen.mobile.data.remote.MigrationApiClient
import com.paulolevill.listen.mobile.data.remote.migrationJsonResponse
import com.paulolevill.listen.mobile.data.remote.migrationSummaryJson
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Verifica, com o cliente HTTP real de migração, que o gate/interceptor
 * revalida o snapshot no despacho: troca de conta, logout ou expiração entre
 * a emissão do contexto pela sessão de execução e o envio HTTP não chega à
 * rede e nunca usa credencial de outra conta.
 */
class MigrationExecutionSessionDispatchTest {

    private lateinit var server: MockWebServer
    private lateinit var tokenStore: FakeTokenStore
    private lateinit var authApi: FakeListenApi
    private lateinit var provider: MigrationSessionProvider
    private lateinit var client: MigrationApiClient
    private lateinit var repository: MigrationRemotePlaylistRepository
    private var nowMillis = 100_000L

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tokenStore = FakeTokenStore()
        authApi = FakeListenApi()
        AuthSession.initialize(tokenStore)
        nowMillis = 100_000L
        provider = MigrationSessionProvider(nowMillis = { nowMillis })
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
    fun accountSwitchBetweenCreateContextAndDispatch_rejectsWithoutPost() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val execution = provider.createExecutionSession("user-A")
            val context = execution.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "local-1"
            )

            login("jwt-secret-B", "user-B")
            server.enqueue(
                migrationJsonResponse(
                    201,
                    migrationSummaryJson(
                        id = "remote-1",
                        name = "Playlist A"
                    )
                )
            )

            val result = repository.createPlaylist(context, "Playlist A")

            assertTrue(result is MigrationRemotePlaylistResult.AuthRejected)
            val rejected = result as MigrationRemotePlaylistResult.AuthRejected
            assertEquals(MigrationAuthFailure.SESSION_CHANGED, rejected.failure)
            assertEquals(0, server.requestCount)
            assertFalse(result.toString().contains("jwt-secret-A"))
            assertFalse(result.toString().contains("jwt-secret-B"))
            assertEquals("jwt-secret-B", AuthSession.currentTokenOrNull())
        }

    @Test
    fun logoutBetweenFetchContextAndDispatch_rejectsWithoutHttp() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val execution = provider.createExecutionSession("user-A")
            val context = execution.createContext(
                MigrationOperationType.FETCH_PLAYLISTS
            )

            AuthSession.logoutAwaiting()
            server.enqueue(migrationJsonResponse(200, "[]"))

            val result = repository.getPlaylists(context)

            assertTrue(result is MigrationRemotePlaylistResult.AuthRejected)
            val rejected = result as MigrationRemotePlaylistResult.AuthRejected
            assertEquals(MigrationAuthFailure.SESSION_CHANGED, rejected.failure)
            assertEquals(0, server.requestCount)
            assertFalse(AuthSession.isLoggedIn)
        }

    @Test
    fun expiredExecutionContext_rejectedBeforeHttpDispatch() = runBlocking {
        login("jwt-secret-A", "user-A")
        val execution = provider.createExecutionSession("user-A")
        val context = execution.createContext(
            MigrationOperationType.FETCH_PLAYLISTS
        )

        nowMillis += MigrationSessionProvider.DEFAULT_CONTEXT_TTL_MILLIS + 1L
        server.enqueue(migrationJsonResponse(200, "[]"))

        val result = repository.getPlaylists(context)

        assertTrue(result is MigrationRemotePlaylistResult.AuthRejected)
        val rejected = result as MigrationRemotePlaylistResult.AuthRejected
        assertEquals(MigrationAuthFailure.CONTEXT_EXPIRED, rejected.failure)
        assertEquals(0, server.requestCount)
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
