package com.paulolevill.listen.mobile.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

class ApiClientTest {

    private lateinit var server: MockWebServer
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun checkHealth_returnsSuccess_whenApiRespondsOk() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"status":"ok"}""")
        )

        val api = ApiClient.createApi(server.url("/").toString())
        val result = ApiClient.checkHealth(api)

        assertTrue(result is ApiResult.Success)
        val success = result as ApiResult.Success
        assertEquals("ok", success.data.status)

        val request = server.takeRequest()
        assertEquals("/health", request.path)
        assertEquals("GET", request.method)
    }

    @Test
    fun checkHealth_returnsHttpError_whenApiRespondsNon2xx() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setBody("internal error")
        )

        val api = ApiClient.createApi(server.url("/").toString())
        val result = ApiClient.checkHealth(api)

        assertTrue(result is ApiResult.HttpError)
        val error = result as ApiResult.HttpError
        assertEquals(500, error.code)
    }

    @Test
    fun checkHealth_returnsInvalidResponse_whenBodyIsMalformed() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"status":""")
        )

        val api = ApiClient.createApi(server.url("/").toString())
        val result = ApiClient.checkHealth(api)

        assertTrue(result is ApiResult.InvalidResponse)
    }

    @Test
    fun checkHealth_returnsTimeout_whenServerDoesNotRespondInTime() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"status":"ok"}""")
                .setBodyDelay(2, TimeUnit.SECONDS)
        )

        val shortTimeoutClient = OkHttpClient.Builder()
            .readTimeout(200, TimeUnit.MILLISECONDS)
            .connectTimeout(200, TimeUnit.MILLISECONDS)
            .writeTimeout(200, TimeUnit.MILLISECONDS)
            .build()

        val api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(shortTimeoutClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ListenApi::class.java)

        val result = ApiClient.checkHealth(api)

        assertTrue(result is ApiResult.Timeout)
    }

    @Test
    fun checkHealth_returnsNetworkError_whenConnectionFails() = runBlocking {
        server.shutdown()

        val api = ApiClient.createApi(server.url("/").toString())
        val result = ApiClient.checkHealth(api)

        assertTrue(result is ApiResult.NetworkError)
    }

    @Test
    fun checkHealth_rethrowsCancellationException() = runBlocking {
        val cancellingApi = object : ListenApi {
            override suspend fun getHealth(): com.paulolevill.listen.mobile.data.remote.dto.HealthResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun searchOverview(query: String): com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun getArtistProfile(name: String): com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun getArtistAlbums(name: String): List<com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse> {
                throw CancellationException("cancelled")
            }

            override suspend fun getAlbumTracks(provider: String, albumId: String, artist: String, album: String): com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun resolveAlbumTracks(
                artist: String,
                album: String
            ): com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun getTrending(): List<com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack> {
                throw CancellationException("cancelled")
            }

            override suspend fun resolvePlayback(
                request: com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolveRequest
            ): com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun getPlaylists(): List<com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse> {
                throw CancellationException("cancelled")
            }

            override suspend fun createPlaylist(request: com.paulolevill.listen.mobile.data.remote.dto.CreatePlaylistRequest): com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun getPlaylist(id: String): com.paulolevill.listen.mobile.data.remote.dto.PlaylistDetailResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun updatePlaylist(id: String, request: com.paulolevill.listen.mobile.data.remote.dto.UpdatePlaylistRequest): com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun deletePlaylist(id: String) {
                throw CancellationException("cancelled")
            }

            override suspend fun uploadPlaylistCover(
                id: String,
                file: okhttp3.MultipartBody.Part
            ): com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun deletePlaylistCover(id: String): com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun searchUsers(query: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserSearchResponse = throw CancellationException("cancelled")
            override suspend fun getPublicUser(username: String): com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse = throw CancellationException("cancelled")
            override suspend fun getPublicUserLikes(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.PublicProfileTrackPageResponse = throw CancellationException("cancelled")
            override suspend fun getPublicUserPlaylists(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.PublicProfilePlaylistPageResponse = throw CancellationException("cancelled")
            override suspend fun getUserFollowers(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserListResponse = throw CancellationException("cancelled")
            override suspend fun getUserFollowing(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserListResponse = throw CancellationException("cancelled")
            override suspend fun getUserFollowStatus(username: String): com.paulolevill.listen.mobile.data.remote.dto.UserFollowStatusResponse = throw CancellationException("cancelled")
            override suspend fun followUser(username: String) = throw CancellationException("cancelled")
            override suspend fun unfollowUser(username: String) = throw CancellationException("cancelled")

            override suspend fun addPlaylistTrack(id: String, track: com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack): com.paulolevill.listen.mobile.data.remote.dto.PlaylistTrackAddResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun reorderPlaylistTracks(id: String, request: com.paulolevill.listen.mobile.data.remote.dto.ReorderPlaylistTracksRequest) {
                throw CancellationException("cancelled")
            }

            override suspend fun removePlaylistTrack(id: String, provider: String, externalId: String) {
                throw CancellationException("cancelled")
            }

            override suspend fun getPublicPlaylists(username: String, offset: Int?, limit: Int?): com.paulolevill.listen.mobile.data.remote.dto.PublicPlaylistPageResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun register(request: com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun login(request: com.paulolevill.listen.mobile.data.remote.dto.LoginRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun loginWithGoogle(request: com.paulolevill.listen.mobile.data.remote.dto.GoogleLoginRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun getMe(): com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun getLyrics(
                title: String,
                artist: String,
                durationSeconds: Int?
            ): com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse {
                throw CancellationException("cancelled")
            }
        }

        try {
            ApiClient.checkHealth(cancellingApi)
            throw AssertionError("Expected CancellationException to be thrown")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
    }
}
