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
import com.paulolevill.listen.mobile.data.remote.migrationTrackJson
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MigrationRemotePlaylistSourceTest {

    private lateinit var server: MockWebServer
    private lateinit var store: FakeTokenStore
    private lateinit var authApi: FakeListenApi
    private var nowMillis = 100_000L
    private lateinit var provider: MigrationSessionProvider
    private lateinit var client: MigrationApiClient
    private lateinit var source: MigrationRemotePlaylistSource
    private var contextCounter = 0

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = FakeTokenStore()
        authApi = FakeListenApi()
        AuthSession.initialize(store)
        nowMillis = 100_000L
        provider = MigrationSessionProvider(nowMillis = { nowMillis })
        client = MigrationApiClient.create(
            gate = provider.gate,
            baseUrl = server.url("/").toString()
        )
        source = MigrationRemotePlaylistSource(client)
    }

    @After
    fun tearDown() {
        client.okHttpClient.dispatcher.executorService.shutdown()
        server.shutdown()
    }

    @Test
    fun getPlaylists_success_returnsValidatedSummariesAndOriginalToken() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            server.enqueue(
                migrationJsonResponse(
                    200,
                    "[${migrationSummaryJson(
                        description = "Minhas favoritas",
                        trackCount = 4,
                        coverUrl = "https://img/capa.jpg"
                    )}]"
                )
            )

            val result = source.getPlaylists(context)

            assertTrue(result is MigrationRemotePlaylistResult.Success)
            val summaries = (result as MigrationRemotePlaylistResult.Success).data
            assertEquals(1, summaries.size)
            assertEquals("Favoritas", summaries.single().name)
            assertEquals(4, summaries.single().trackCount)
            assertEquals("Minhas favoritas", summaries.single().description)
            assertFalse(result.toString().contains("jwt-secret-A"))
            assertFalse(result.toString().contains("Bearer"))

            val recorded = server.takeRequest()
            assertEquals("GET", recorded.method)
            assertEquals("/api/playlists", recorded.path)
            assertEquals("Bearer jwt-secret-A", recorded.getHeader("Authorization"))
        }

    @Test
    fun getPlaylistDetail_success_returnsRealTracks() = runBlocking {
        login("jwt-secret-A", "user-A")
        val playlistId = "11111111-2222-3333-4444-555555555555"
        val context = provider.createContext(
            MigrationOperationType.GET_PLAYLIST_DETAIL,
            "user-A"
        )
        server.enqueue(
            migrationJsonResponse(
                200,
                migrationDetailJson(
                    id = playlistId,
                    name = "Favoritas",
                    description = "Minhas favoritas",
                    tracksJson = "[${migrationTrackJson()},${
                        migrationTrackJson(
                            externalId = "v2",
                            title = "Track 2",
                            artist = "Artist 2",
                            album = "Album 2",
                            durationSeconds = 210
                        )
                    }]"
                )
            )
        )

        val result = source.getPlaylistDetail(context, playlistId)

        assertTrue(result is MigrationRemotePlaylistResult.Success)
        val detail = (result as MigrationRemotePlaylistResult.Success).data
        assertEquals(playlistId, detail.id)
        assertEquals("Favoritas", detail.name)
        assertEquals(2, detail.tracks.size)
        assertEquals("v1", detail.tracks[0].externalId)
        assertEquals("Track 2", detail.tracks[1].title)

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/api/playlists/$playlistId", recorded.path)
        assertEquals("Bearer jwt-secret-A", recorded.getHeader("Authorization"))
    }

    @Test
    fun createPlaylist_success_returnsCreatedRemoteIdAndPrivateBody() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-1"
            )
            server.enqueue(
                migrationJsonResponse(
                    201,
                    migrationSummaryJson(
                        id = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                        name = "Viagem"
                    )
                )
            )

            val result = source.createPlaylist(context, "Viagem")

            assertTrue(result is MigrationRemotePlaylistResult.Success)
            val created = (result as MigrationRemotePlaylistResult.Success).data
            assertEquals(
                "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                created.id
            )
            assertEquals("Viagem", created.name)
            assertEquals(0, created.trackCount)

            val recorded = server.takeRequest()
            assertEquals("POST", recorded.method)
            assertEquals("/api/playlists", recorded.path)
            assertEquals("Bearer jwt-secret-A", recorded.getHeader("Authorization"))
            val body = recorded.body.readUtf8()
            assertTrue(body.contains("\"name\":\"Viagem\""))
            assertTrue(body.contains("\"isPublic\":false"))
            assertFalse(body.contains("description"))
            assertFalse(body.contains("jwt-secret-A"))
        }

    @Test
    fun http400_returnsValidationError() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        server.enqueue(migrationErrorResponse(400, "Nome inválido."))

        val result = source.getPlaylists(context)

        assertTrue(result is MigrationRemotePlaylistResult.ValidationError)
        val failure = result as MigrationRemotePlaylistResult.ValidationError
        assertEquals(400, failure.statusCode)
        assertEquals("Nome inválido.", failure.message)
        assertFalse(failure.toString().contains("jwt-secret-A"))
    }

    @Test
    fun http401_returnsUnauthorizedWithoutInvalidatingNormalSession() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            server.enqueue(migrationErrorResponse(401, "Sessão expirada."))

            val result = source.getPlaylists(context)

            assertTrue(result is MigrationRemotePlaylistResult.Unauthorized)
            val failure = result as MigrationRemotePlaylistResult.Unauthorized
            assertEquals(401, failure.statusCode)
            assertEquals("Sessão expirada.", failure.message)
            assertTrue(AuthSession.isLoggedIn)
            assertEquals("jwt-secret-A", AuthSession.currentTokenOrNull())
            assertEquals("jwt-secret-A", store.stored?.token)
            assertEquals(0, store.clearCalls)
            assertFalse(failure.toString().contains("jwt-secret-A"))
            assertEquals(1, server.requestCount)
        }

    @Test
    fun http403_returnsForbidden() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        server.enqueue(migrationErrorResponse(403, "Acesso proibido."))

        val result = source.getPlaylists(context)

        assertTrue(result is MigrationRemotePlaylistResult.Forbidden)
        val failure = result as MigrationRemotePlaylistResult.Forbidden
        assertEquals(403, failure.statusCode)
        assertEquals("Acesso proibido.", failure.message)
    }

    @Test
    fun http429_returnsRateLimited() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        server.enqueue(
            migrationErrorResponse(429, "Muitas requisições.")
        )

        val result = source.getPlaylists(context)

        assertTrue(result is MigrationRemotePlaylistResult.RateLimited)
        val failure = result as MigrationRemotePlaylistResult.RateLimited
        assertEquals(429, failure.statusCode)
        assertEquals("Muitas requisições.", failure.message)
    }

    @Test
    fun http408_returnsTimeoutPreservingStatus() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        server.enqueue(migrationErrorResponse(408, "Tempo esgotado."))

        val result = source.getPlaylists(context)

        assertTrue(result is MigrationRemotePlaylistResult.Timeout)
        val failure = result as MigrationRemotePlaylistResult.Timeout
        assertEquals(408, failure.statusCode)
        assertEquals("Tempo esgotado.", failure.message)
    }

    @Test
    fun http5xx_onRead_returnsServerError() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        server.enqueue(migrationErrorResponse(503, "Indisponível."))

        val result = source.getPlaylists(context)

        assertTrue(result is MigrationRemotePlaylistResult.ServerError)
        val failure = result as MigrationRemotePlaylistResult.ServerError
        assertEquals(503, failure.statusCode)
        assertEquals("Indisponível.", failure.message)
    }

    @Test
    fun http5xx_onWrite_returnsAmbiguousPreservingStatusAndNoRetry() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-1"
            )
            server.enqueue(migrationErrorResponse(500, "Erro interno."))

            val result = source.createPlaylist(context, "Viagem")

            assertTrue(result is MigrationRemotePlaylistResult.Ambiguous)
            val ambiguous = result as MigrationRemotePlaylistResult.Ambiguous
            assertEquals(MigrationAmbiguousCause.SERVER_ERROR, ambiguous.cause)
            assertEquals(500, ambiguous.statusCode)
            assertEquals("Erro interno.", ambiguous.message)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun http408_onWrite_returnsAmbiguousTimeout() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )
        server.enqueue(migrationErrorResponse(408, "Tempo esgotado."))

        val result = source.createPlaylist(context, "Viagem")

        assertTrue(result is MigrationRemotePlaylistResult.Ambiguous)
        val ambiguous = result as MigrationRemotePlaylistResult.Ambiguous
        assertEquals(MigrationAmbiguousCause.TIMEOUT, ambiguous.cause)
        assertEquals(408, ambiguous.statusCode)
        assertEquals("Tempo esgotado.", ambiguous.message)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun write4xx_returnsDefinitiveTypedFailuresWithoutRetry() = runBlocking {
        login("jwt-secret-A", "user-A")
        val cases = listOf(
            400 to MigrationRemotePlaylistResult.ValidationError::class.java,
            401 to MigrationRemotePlaylistResult.Unauthorized::class.java,
            403 to MigrationRemotePlaylistResult.Forbidden::class.java,
            429 to MigrationRemotePlaylistResult.RateLimited::class.java
        )

        cases.forEach { (status, expectedType) ->
            val context = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-${contextCounter++}"
            )
            server.enqueue(migrationErrorResponse(status, "erro-$status"))

            val result = source.createPlaylist(context, "Viagem")

            assertTrue(
                "status $status produziu ${result::class.java}",
                expectedType.isInstance(result)
            )
            assertFalse(result is MigrationRemotePlaylistResult.Success)
        }
        assertEquals(cases.size, server.requestCount)
    }

    @Test
    fun malformedBody_onRead_returnsInvalidResponse() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        server.enqueue(migrationJsonResponse(200, "not-json"))

        val result = source.getPlaylists(context)

        assertTrue(result is MigrationRemotePlaylistResult.InvalidResponse)
        assertFalse(result.toString().contains("jwt-secret-A"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun emptyBody_onRead_returnsInvalidResponse() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        server.enqueue(migrationJsonResponse(200, ""))

        val result = source.getPlaylists(context)

        assertTrue(result is MigrationRemotePlaylistResult.InvalidResponse)
        val invalid = result as MigrationRemotePlaylistResult.InvalidResponse
        assertEquals(null, invalid.statusCode)
        assertEquals("Resposta inválida do servidor.", invalid.message)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun emptyBody_onWrite_returnsAmbiguousInvalidResponse() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )
        server.enqueue(migrationJsonResponse(201, ""))

        val result = source.createPlaylist(context, "Viagem")

        assertTrue(result is MigrationRemotePlaylistResult.Ambiguous)
        val ambiguous = result as MigrationRemotePlaylistResult.Ambiguous
        assertEquals(MigrationAmbiguousCause.INVALID_RESPONSE, ambiguous.cause)
        assertEquals(null, ambiguous.statusCode)
        assertEquals("Resposta inválida do servidor.", ambiguous.message)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun validJsonWithBlankRequiredFields_onRead_returnsInvalidResponse() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val fetchContext = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            server.enqueue(
                migrationJsonResponse(
                    200,
                    "[${migrationSummaryJson(name = "   ")}]"
                )
            )

            val listResult = source.getPlaylists(fetchContext)

            assertTrue(listResult is MigrationRemotePlaylistResult.InvalidResponse)
            val invalid = listResult as MigrationRemotePlaylistResult.InvalidResponse
            assertEquals(200, invalid.statusCode)

            val detailContext = provider.createContext(
                MigrationOperationType.GET_PLAYLIST_DETAIL,
                "user-A"
            )
            server.enqueue(
                migrationJsonResponse(
                    200,
                    """{"id":"p1","name":"Favoritas"}"""
                )
            )

            val detailResult = source.getPlaylistDetail(detailContext, "p1")

            assertTrue(detailResult is MigrationRemotePlaylistResult.InvalidResponse)
        }

    @Test
    fun invalidOrMissingFields_onWrite_returnsAmbiguousInvalidResponse() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val malformedContext = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-1"
            )
            server.enqueue(migrationJsonResponse(201, "not-json"))

            val malformed = source.createPlaylist(malformedContext, "Viagem")

            assertTrue(malformed is MigrationRemotePlaylistResult.Ambiguous)
            assertEquals(
                MigrationAmbiguousCause.INVALID_RESPONSE,
                (malformed as MigrationRemotePlaylistResult.Ambiguous).cause
            )

            val blankNameContext = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-2"
            )
            server.enqueue(
                migrationJsonResponse(
                    201,
                    migrationSummaryJson(name = " ")
                )
            )

            val blankName = source.createPlaylist(blankNameContext, "Viagem")

            assertTrue(blankName is MigrationRemotePlaylistResult.Ambiguous)
            val ambiguous = blankName as MigrationRemotePlaylistResult.Ambiguous
            assertEquals(
                MigrationAmbiguousCause.INVALID_RESPONSE,
                ambiguous.cause
            )
            assertEquals(201, ambiguous.statusCode)
            assertEquals(2, server.requestCount)
        }

    @Test
    fun transportTimeout_onRead_returnsTimeout() = runBlocking {
        login("jwt-secret-A", "user-A")
        val fakeApi = FakeMigrationListenApi().apply {
            getPlaylistsHandler = {
                throw SocketTimeoutException("read timed out")
            }
        }
        val fakeSource = MigrationRemotePlaylistSource(fakeApi)
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )

        val result = fakeSource.getPlaylists(context)

        assertTrue(result is MigrationRemotePlaylistResult.Timeout)
        val failure = result as MigrationRemotePlaylistResult.Timeout
        assertEquals(null, failure.statusCode)
        assertFalse(failure.toString().contains("jwt-secret-A"))
        assertEquals(1, fakeApi.getPlaylistsCalls)
    }

    @Test
    fun transportTimeout_onWrite_returnsAmbiguousTimeout() = runBlocking {
        login("jwt-secret-A", "user-A")
        val fakeApi = FakeMigrationListenApi().apply {
            createPlaylistHandler = { _, _ ->
                throw SocketTimeoutException("read timed out")
            }
        }
        val fakeSource = MigrationRemotePlaylistSource(fakeApi)
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )

        val result = fakeSource.createPlaylist(context, "Viagem")

        assertTrue(result is MigrationRemotePlaylistResult.Ambiguous)
        val ambiguous = result as MigrationRemotePlaylistResult.Ambiguous
        assertEquals(MigrationAmbiguousCause.TIMEOUT, ambiguous.cause)
        assertEquals(null, ambiguous.statusCode)
        assertEquals(1, fakeApi.createPlaylistCalls)
    }

    @Test
    fun ioException_onRead_returnsConnectionFailureWithoutToken() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val fakeApi = FakeMigrationListenApi().apply {
                getPlaylistsHandler = { throw IOException("socket fechado") }
            }
            val fakeSource = MigrationRemotePlaylistSource(fakeApi)
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )

            val result = fakeSource.getPlaylists(context)

            assertTrue(result is MigrationRemotePlaylistResult.ConnectionFailure)
            val failure =
                result as MigrationRemotePlaylistResult.ConnectionFailure
            assertFalse(failure.message.orEmpty().contains("jwt-secret-A"))
            assertFalse(failure.toString().contains("jwt-secret-A"))
        }

    @Test
    fun ioException_onWrite_distinguishesBeforeSendFromUncertainFailure() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val connectApi = FakeMigrationListenApi().apply {
                createPlaylistHandler = { _, _ ->
                    throw ConnectException("connection refused")
                }
            }
            val connectContext = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-1"
            )

            val beforeSend = MigrationRemotePlaylistSource(connectApi)
                .createPlaylist(connectContext, "Viagem")

            assertTrue(
                beforeSend is MigrationRemotePlaylistResult.ConnectionFailure
            )

            val brokenApi = FakeMigrationListenApi().apply {
                createPlaylistHandler = { _, _ ->
                    throw IOException("unexpected end of stream")
                }
            }
            val brokenContext = provider.createContext(
                MigrationOperationType.CREATE_PLAYLIST,
                "user-A",
                "local-2"
            )

            val uncertain = MigrationRemotePlaylistSource(brokenApi)
                .createPlaylist(brokenContext, "Viagem")

            assertTrue(uncertain is MigrationRemotePlaylistResult.Ambiguous)
            assertEquals(
                MigrationAmbiguousCause.CONNECTION_FAILURE,
                (uncertain as MigrationRemotePlaylistResult.Ambiguous).cause
            )
        }

    @Test
    fun cancellation_isAlwaysPropagated() = runBlocking {
        login("jwt-secret-A", "user-A")
        val fakeApi = FakeMigrationListenApi().apply {
            getPlaylistsHandler = {
                throw CancellationException("cancelado pelo chamador")
            }
        }
        val fakeSource = MigrationRemotePlaylistSource(fakeApi)
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )

        val caught = try {
            fakeSource.getPlaylists(context)
            null
        } catch (error: CancellationException) {
            error
        }

        assertNotNull(caught)
        assertEquals("cancelado pelo chamador", caught!!.message)
        assertEquals(1, fakeApi.getPlaylistsCalls)
    }

    @Test
    fun sessionChangedBeforeDispatch_rejectsContextAndSendsNothing() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            login("jwt-secret-B", "user-B")
            server.enqueue(
                migrationJsonResponse(200, "[]")
            )

            val result = source.getPlaylists(context)

            assertTrue(result is MigrationRemotePlaylistResult.AuthRejected)
            val rejected = result as MigrationRemotePlaylistResult.AuthRejected
            assertEquals(MigrationAuthFailure.SESSION_CHANGED, rejected.failure)
            assertEquals(0, server.requestCount)
            assertTrue(AuthSession.isLoggedIn)
            assertEquals("jwt-secret-B", AuthSession.currentTokenOrNull())
            assertFalse(rejected.message.orEmpty().contains("jwt-secret-A"))
            assertFalse(rejected.message.orEmpty().contains("jwt-secret-B"))
        }

    @Test
    fun expiredContext_isRejectedBeforeNetwork() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        nowMillis += MigrationSessionProvider.DEFAULT_CONTEXT_TTL_MILLIS + 1
        server.enqueue(migrationJsonResponse(200, "[]"))

        val result = source.getPlaylists(context)

        assertTrue(result is MigrationRemotePlaylistResult.AuthRejected)
        assertEquals(
            MigrationAuthFailure.CONTEXT_EXPIRED,
            (result as MigrationRemotePlaylistResult.AuthRejected).failure
        )
        assertEquals(0, server.requestCount)
    }

    @Test
    fun contextFromAnotherProvider_isRejectedBeforeNetwork() = runBlocking {
        login("jwt-secret-A", "user-A")
        val otherProvider = MigrationSessionProvider(
            nowMillis = { nowMillis },
            nonceGenerator = { "foreign-nonce" }
        )
        val foreignContext = otherProvider.createContext(
            MigrationOperationType.FETCH_PLAYLISTS,
            "user-A"
        )
        server.enqueue(migrationJsonResponse(200, "[]"))

        val result = source.getPlaylists(foreignContext)

        assertTrue(result is MigrationRemotePlaylistResult.AuthRejected)
        assertEquals(
            MigrationAuthFailure.INVALID_CONTEXT,
            (result as MigrationRemotePlaylistResult.AuthRejected).failure
        )
        assertEquals(0, server.requestCount)
    }

    @Test
    fun contextForDifferentOperationType_isRejectedBeforeNetwork() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            server.enqueue(
                migrationJsonResponse(201, migrationSummaryJson())
            )

            val result = source.createPlaylist(context, "Viagem")

            assertTrue(result is MigrationRemotePlaylistResult.AuthRejected)
            assertEquals(
                MigrationAuthFailure.INVALID_CONTEXT,
                (result as MigrationRemotePlaylistResult.AuthRejected).failure
            )
            assertEquals(0, server.requestCount)
        }

    @Test
    fun reusedContext_isRejectedOnSecondDispatchAndNeverRetried() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            server.enqueue(migrationJsonResponse(200, "[]"))
            server.enqueue(migrationJsonResponse(200, "[]"))

            val first = source.getPlaylists(context)
            val second = source.getPlaylists(context)

            assertTrue(first is MigrationRemotePlaylistResult.Success)
            assertTrue(second is MigrationRemotePlaylistResult.AuthRejected)
            assertEquals(
                MigrationAuthFailure.CONTEXT_ALREADY_USED,
                (second as MigrationRemotePlaylistResult.AuthRejected).failure
            )
            assertEquals(1, server.requestCount)
        }

    private suspend fun login(token: String, userId: String) {
        loginForMigration(authApi, token, userId)
    }
}
