package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.auth.FakeListenApi
import com.paulolevill.listen.mobile.data.auth.FakeTokenStore
import com.paulolevill.listen.mobile.data.auth.MigrationAuthException
import com.paulolevill.listen.mobile.data.auth.MigrationAuthFailure
import com.paulolevill.listen.mobile.data.auth.MigrationOperationType
import com.paulolevill.listen.mobile.data.auth.MigrationSessionProvider
import com.paulolevill.listen.mobile.data.auth.testAuthResponse
import com.paulolevill.listen.mobile.data.auth.testUserProfile
import com.paulolevill.listen.mobile.data.remote.dto.MigrationCreatePlaylistRequest
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistSummaryResponse
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Tag

class MigrationListenApiTest {

    private lateinit var server: MockWebServer
    private lateinit var store: FakeTokenStore
    private lateinit var authApi: FakeListenApi
    private lateinit var provider: MigrationSessionProvider
    private lateinit var client: MigrationApiClient
    private lateinit var api: MigrationListenApi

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
        api = client.createApi(MigrationListenApi::class.java)
    }

    @After
    fun tearDown() {
        client.okHttpClient.dispatcher.executorService.shutdown()
        server.shutdown()
    }

    @Test
    fun getPlaylists_usesGetRouteAndForwardsContextOnlyAsAuthorizationHeader() =
        runBlocking {
            login("jwt-secret-A", "user-A")
            val context = provider.createContext(
                MigrationOperationType.FETCH_PLAYLISTS,
                "user-A"
            )
            server.enqueue(
                migrationJsonResponse(
                    200,
                    "[${migrationSummaryJson(trackCount = 2)}]"
                )
            )

            val response = api.getPlaylists(context)

            assertTrue(response.isSuccessful)
            assertEquals(200, response.code())
            val summary = response.body()!!.single()
            assertEquals("11111111-2222-3333-4444-555555555555", summary.id)
            assertEquals("Favoritas", summary.name)
            assertEquals(2, summary.trackCount)
            assertNull(summary.description)
            assertNull(summary.coverUrl)
            assertEquals("2026-12-14T14:00:00Z", summary.updatedAtUtc)

            val recorded = server.takeRequest()
            assertEquals("GET", recorded.method)
            assertEquals("/api/playlists", recorded.path)
            assertEquals("Bearer jwt-secret-A", recorded.getHeader("Authorization"))
            assertNull(recorded.requestUrl?.query)
            assertFalse(recorded.requestUrl.toString().contains("jwt-secret-A"))
            assertFalse(context.toString().contains("jwt-secret-A"))
            assertFalse(summary.toString().contains("jwt-secret-A"))
        }

    @Test
    fun createPlaylist_postsOnlyNameAndExplicitPrivateFlag() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )
        server.enqueue(
            migrationJsonResponse(201, migrationSummaryJson(name = "Viagem"))
        )

        val response = api.createPlaylist(
            context,
            MigrationCreatePlaylistRequest(name = "Viagem", isPublic = false)
        )

        assertTrue(response.isSuccessful)
        assertEquals(201, response.code())
        assertEquals("Viagem", response.body()!!.name)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/api/playlists", recorded.path)
        assertEquals("Bearer jwt-secret-A", recorded.getHeader("Authorization"))
        assertEquals("/api/playlists", recorded.requestUrl?.encodedPath)
        assertFalse(recorded.requestUrl.toString().contains("jwt-secret-A"))

        val body = recorded.body.readUtf8()
        val jsonObject = Json.parseToJsonElement(body).jsonObject
        assertEquals(setOf("name", "isPublic"), jsonObject.keys)
        assertEquals("Viagem", jsonObject.getValue("name").jsonPrimitive.content)
        assertFalse(jsonObject.getValue("isPublic").jsonPrimitive.boolean)
        assertFalse(body.contains("jwt-secret-A"))
        assertFalse(body.contains("description"))
        assertFalse(body.contains("context"))
    }

    @Test
    fun getPlaylistDetail_usesGuidRouteAndDeserializesTracks() = runBlocking {
        login("jwt-secret-A", "user-A")
        val playlistId = "11111111-2222-3333-4444-555555555555"
        val context = provider.createContext(
            MigrationOperationType.GET_PLAYLIST_DETAIL,
            "user-A"
        )
        val tracks = "[${migrationTrackJson()},${
            migrationTrackJson(
                externalId = "v2",
                title = "Track 2",
                artist = "Artist 2",
                album = "Album 2",
                durationSeconds = 240
            )
        }]"
        server.enqueue(
            migrationJsonResponse(
                200,
                migrationDetailJson(
                    id = playlistId,
                    name = "Favoritas",
                    description = "Minhas favoritas",
                    tracksJson = tracks
                )
            )
        )

        val response = api.getPlaylistDetail(context, playlistId)

        assertTrue(response.isSuccessful)
        val detail = response.body()!!
        assertEquals(playlistId, detail.id)
        assertEquals("Favoritas", detail.name)
        assertEquals("Minhas favoritas", detail.description)
        assertEquals(2, detail.tracks.size)
        assertEquals("v1", detail.tracks[0].externalId)
        assertEquals("Track 2", detail.tracks[1].title)

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/api/playlists/$playlistId", recorded.path)
        assertEquals("Bearer jwt-secret-A", recorded.getHeader("Authorization"))
        assertFalse(recorded.requestUrl.toString().contains("jwt-secret-A"))
    }

    @Test
    fun requestWithoutContextTag_isRejectedBeforeNetwork() = runBlocking {
        login("jwt-secret-A", "user-A")
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("[]")
        )
        val noContextApi = client.createApi(NoContextApi::class.java)

        val caught = try {
            noContextApi.getPlaylists()
            null
        } catch (error: Throwable) {
            error
        }

        assertTrue(caught is MigrationAuthException)
        assertEquals(
            MigrationAuthFailure.MISSING_CONTEXT,
            (caught as MigrationAuthException).failure
        )
        assertEquals(0, server.requestCount)
        assertFalse(caught.message.orEmpty().contains("jwt-secret-A"))
    }

    @Test
    fun allDeclaredOperationsRequireAuthContextParameterAnnotatedWithTag() {
        val methods = MigrationListenApi::class.java.declaredMethods
        assertEquals(
            setOf("getPlaylists", "createPlaylist", "getPlaylistDetail"),
            methods.map { it.name }.toSet()
        )

        methods.forEach { method ->
            val contextIndex = method.parameterTypes.indexOf(
                com.paulolevill.listen.mobile.data.auth.MigrationAuthContext::class.java
            )
            assertTrue(
                "${method.name} sem MigrationAuthContext",
                contextIndex >= 0
            )
            assertTrue(
                "${method.name} sem @Tag",
                method.parameterAnnotations[contextIndex].any { it is Tag }
            )
        }
    }

    @Test
    fun authRejectedRequestDoesNotReachServer() = runBlocking {
        login("jwt-secret-A", "user-A")
        val context = provider.createContext(
            MigrationOperationType.CREATE_PLAYLIST,
            "user-A",
            "local-1"
        )
        login("jwt-secret-B", "user-B")
        server.enqueue(
            migrationJsonResponse(201, migrationSummaryJson())
        )

        val caught = try {
            api.createPlaylist(
                context,
                MigrationCreatePlaylistRequest(name = "Viagem", isPublic = false)
            )
            null
        } catch (error: Throwable) {
            error
        }

        assertTrue(caught is MigrationAuthException)
        assertEquals(
            MigrationAuthFailure.SESSION_CHANGED,
            (caught as MigrationAuthException).failure
        )
        assertEquals(0, server.requestCount)
        assertFalse(caught.message.orEmpty().contains("jwt-secret-A"))
        assertFalse(caught.message.orEmpty().contains("jwt-secret-B"))
    }

    private suspend fun login(token: String, userId: String) {
        authApi.loginResponse = testAuthResponse(
            token = token,
            user = testUserProfile().copy(id = userId)
        )
        assertTrue(
            AuthSession.login(authApi, "a@b.com", "senha123") is
                com.paulolevill.listen.mobile.data.auth.AuthResult.Success
        )
    }

    private interface NoContextApi {

        @GET("api/playlists")
        suspend fun getPlaylists(): Response<List<MigrationPlaylistSummaryResponse>>
    }
}
