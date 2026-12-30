package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AlbumLoaderTest {

    private val trackJson = """{"provider":"youtube","externalId":"t1","title":"Song A","artist":"Eminem","album":"Recovery","durationSeconds":200,"artworkUrl":"","streamUrl":"https://host/stream/t1","trackNumber":1}"""

    private val loadedTracklistJson =
        """{"status":"loaded","expectedTracks":2,"tracks":[$trackJson,{"provider":"youtube","externalId":"t2","title":"Song B","artist":"Eminem","album":"Recovery","durationSeconds":180,"artworkUrl":"","streamUrl":"https://host/stream/t2","trackNumber":2}]}"""

    private val partialTracklistJson =
        """{"status":"partial","expectedTracks":3,"tracks":[$trackJson,{"provider":"deezer","externalId":"d2","title":"Song B","artist":"Eminem","album":"Recovery","durationSeconds":180,"artworkUrl":"","streamUrl":"","trackNumber":2}]}"""

    @Test
    fun loadAlbumUiState_mapsLoadedStatusToLoaded() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody(loadedTracklistJson))
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val state = repository.loadAlbumUiState("deezer", "103248", "Eminem", "Recovery")

            assertTrue(state is AlbumUiState.Loaded)
            val loaded = state as AlbumUiState.Loaded
            assertEquals("loaded", loaded.tracklist.status)
            assertEquals(2, loaded.tracklist.tracks.size)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadAlbumUiState_mapsPartialStatusToLoadedPreservingStatus() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody(partialTracklistJson))
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val state = repository.loadAlbumUiState("deezer", "103248", "Eminem", "Recovery")

            assertTrue(state is AlbumUiState.Loaded)
            val loaded = state as AlbumUiState.Loaded
            assertEquals("partial", loaded.tracklist.status)
            assertEquals(2, loaded.tracklist.tracks.size)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadAlbumUiState_mapsEmptyStatusToEmpty() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"empty","expectedTracks":0,"tracks":[]}""")
        )
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val state = repository.loadAlbumUiState("deezer", "103248", "Eminem", "Recovery")

            assertTrue(state is AlbumUiState.Empty)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadAlbumUiState_mapsEmptyTrackListToEmpty() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"loaded","expectedTracks":0,"tracks":[]}""")
        )
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val state = repository.loadAlbumUiState("deezer", "103248", "Eminem", "Recovery")

            assertTrue(state is AlbumUiState.Empty)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadAlbumUiState_mapsHttpErrorToError() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(502))
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val state = repository.loadAlbumUiState("deezer", "103248", "Eminem", "Recovery")

            assertTrue(state is AlbumUiState.Error)
            assertTrue((state as AlbumUiState.Error).message.isNotBlank())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadAlbumUiState_propagatesCancellation() = runTest {
        val cancellingApi = object : ListenApi {
            override suspend fun getHealth(): com.paulolevill.listen.mobile.data.remote.dto.HealthResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun searchOverview(query: String): com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun getArtistProfile(name: String): com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun getArtistAlbums(name: String): List<com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse> {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun getAlbumTracks(provider: String, albumId: String, artist: String, album: String): AlbumTracklistResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun resolveAlbumTracks(artist: String, album: String): AlbumTracklistResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun getTrending(): List<com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack> {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun resolvePlayback(
                request: com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolveRequest
            ): com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun getPlaylists(): List<com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse> {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun createPlaylist(request: com.paulolevill.listen.mobile.data.remote.dto.CreatePlaylistRequest): com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun getPlaylist(id: String): com.paulolevill.listen.mobile.data.remote.dto.PlaylistDetailResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun updatePlaylist(id: String, request: com.paulolevill.listen.mobile.data.remote.dto.UpdatePlaylistRequest): com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun deletePlaylist(id: String) {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun uploadPlaylistCover(
                id: String,
                file: okhttp3.MultipartBody.Part
            ): com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun deletePlaylistCover(id: String): com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun searchUsers(query: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserSearchResponse = throw CancellationException("cancelled tracklist")
            override suspend fun getPublicUser(username: String): com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse = throw CancellationException("cancelled tracklist")
            override suspend fun getPublicUserLikes(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.PublicProfileTrackPageResponse = throw CancellationException("cancelled tracklist")
            override suspend fun getPublicUserPlaylists(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.PublicProfilePlaylistPageResponse = throw CancellationException("cancelled tracklist")
            override suspend fun getUserFollowers(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserListResponse = throw CancellationException("cancelled tracklist")
            override suspend fun getUserFollowing(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserListResponse = throw CancellationException("cancelled tracklist")
            override suspend fun getUserFollowStatus(username: String): com.paulolevill.listen.mobile.data.remote.dto.UserFollowStatusResponse = throw CancellationException("cancelled tracklist")
            override suspend fun followUser(username: String) = throw CancellationException("cancelled tracklist")
            override suspend fun unfollowUser(username: String) = throw CancellationException("cancelled tracklist")

            override suspend fun addPlaylistTrack(id: String, track: com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack): com.paulolevill.listen.mobile.data.remote.dto.PlaylistTrackAddResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun reorderPlaylistTracks(id: String, request: com.paulolevill.listen.mobile.data.remote.dto.ReorderPlaylistTracksRequest) {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun removePlaylistTrack(id: String, provider: String, externalId: String) {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun getPublicPlaylists(username: String, offset: Int?, limit: Int?): com.paulolevill.listen.mobile.data.remote.dto.PublicPlaylistPageResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun register(request: com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun login(request: com.paulolevill.listen.mobile.data.remote.dto.LoginRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun loginWithGoogle(request: com.paulolevill.listen.mobile.data.remote.dto.GoogleLoginRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun getMe(): com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse {
                throw CancellationException("cancelled tracklist")
            }

            override suspend fun getLyrics(
                title: String,
                artist: String,
                durationSeconds: Int?
            ): com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse {
                throw CancellationException("cancelled tracklist")
            }
        }

        val repository = CatalogAlbumRepository(cancellingApi)

        try {
            repository.loadAlbumUiState("deezer", "103248", "Eminem", "Recovery")
            fail("Expected CancellationException to be thrown")
        } catch (e: CancellationException) {
            assertEquals("cancelled tracklist", e.message)
        }
    }
}
