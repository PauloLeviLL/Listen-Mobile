package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ArtistProfileLoaderTest {

    @Test
    fun loadArtistProfileUiState_returnsProfileAndDiscographyWithSuccess() = runTest {
        val profileBody = profileJson(name = "Eminem", albumsJson = """[{"id":"in-profile","title":"Should not be used","artist":"Eminem","artworkUrl":"","trackCount":0,"tracks":[],"sourceProvider":null,"sourceAlbumId":null,"tracksLoaded":true}]""")
        val albumsBody = """[{"id":"alb1","title":"The Eminem Show","artist":"Eminem","artworkUrl":"","trackCount":20,"tracks":[],"sourceProvider":"deezer","sourceAlbumId":"103248","tracksLoaded":false}]"""

        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/catalog/artist/Eminem" -> MockResponse().setResponseCode(200).setBody(profileBody)
                    "/api/catalog/artist/Eminem/albums" -> MockResponse().setResponseCode(200).setBody(albumsBody)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.loadArtistProfileUiState("Eminem")

            assertTrue(result is ArtistProfileUiState.ProfileLoaded)
            val loaded = result as ArtistProfileUiState.ProfileLoaded
            assertEquals("Eminem", loaded.profile.name)
            assertTrue(loaded.discography is DiscographyUiState.Success)
            val albums = (loaded.discography as DiscographyUiState.Success).albums
            assertEquals(1, albums.size)
            assertEquals("alb1", albums.single().id)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadArtistProfileUiState_returnsEmptyDiscographyAsSuccess() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/catalog/artist/Eminem" -> MockResponse().setResponseCode(200).setBody(profileJson("Eminem"))
                    "/api/catalog/artist/Eminem/albums" -> MockResponse().setResponseCode(200).setBody("[]")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.loadArtistProfileUiState("Eminem")

            assertTrue(result is ArtistProfileUiState.ProfileLoaded)
            val loaded = result as ArtistProfileUiState.ProfileLoaded
            assertTrue(loaded.discography is DiscographyUiState.Success)
            assertTrue((loaded.discography as DiscographyUiState.Success).albums.isEmpty())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadArtistProfileUiState_keepsProfileWhenDiscographyFails() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/catalog/artist/Eminem" -> MockResponse().setResponseCode(200).setBody(profileJson("Eminem"))
                    "/api/catalog/artist/Eminem/albums" -> MockResponse().setResponseCode(502)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.loadArtistProfileUiState("Eminem")

            assertTrue(result is ArtistProfileUiState.ProfileLoaded)
            val loaded = result as ArtistProfileUiState.ProfileLoaded
            assertEquals("Eminem", loaded.profile.name)
            assertTrue(loaded.discography is DiscographyUiState.Error)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadArtistProfileUiState_returnsMainErrorWhenProfileFails() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/catalog/artist/Eminem" -> MockResponse().setResponseCode(500)
                    "/api/catalog/artist/Eminem/albums" -> MockResponse().setResponseCode(200).setBody("[]")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.loadArtistProfileUiState("Eminem")

            assertTrue(result is ArtistProfileUiState.Error)
            assertTrue((result as ArtistProfileUiState.Error).message.isNotBlank())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadArtistDiscographyUiState_retriesOnlyDiscography() = runTest {
        var albumRequests = 0
        var profileRequests = 0

        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/api/catalog/artist/Eminem" -> {
                        profileRequests++
                        MockResponse().setResponseCode(200).setBody(profileJson("Eminem"))
                    }

                    "/api/catalog/artist/Eminem/albums" -> {
                        albumRequests++
                        if (albumRequests == 1) {
                            MockResponse().setResponseCode(502)
                        } else {
                            MockResponse().setResponseCode(200).setBody(
                                """[{"id":"alb1","title":"Recovery","artist":"Eminem","artworkUrl":"","trackCount":17,"tracks":[],"sourceProvider":"deezer","sourceAlbumId":"103249","tracksLoaded":false}]"""
                            )
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val initial = repository.loadArtistProfileUiState("Eminem")
            assertTrue(initial is ArtistProfileUiState.ProfileLoaded)
            assertTrue((initial as ArtistProfileUiState.ProfileLoaded).discography is DiscographyUiState.Error)

            val retry = repository.loadArtistDiscographyUiState("Eminem")

            assertTrue(retry is DiscographyUiState.Success)
            val albums = (retry as DiscographyUiState.Success).albums
            assertEquals("alb1", albums.single().id)
            assertEquals(1, profileRequests)
            assertEquals(2, albumRequests)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadArtistProfileUiState_propagatesCancellationFromProfile() = runTest {
        val cancellingApi = object : ListenApi {
            override suspend fun getHealth(): com.paulolevill.listen.mobile.data.remote.dto.HealthResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun searchOverview(query: String): com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun getArtistProfile(name: String): ArtistProfileResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun getArtistAlbums(name: String): List<RecommendedAlbumResponse> {
                return emptyList()
            }

            override suspend fun getAlbumTracks(provider: String, albumId: String, artist: String, album: String): com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun resolveAlbumTracks(
                artist: String,
                album: String
            ): com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun getTrending(): List<com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack> {
                throw CancellationException("cancelled profile")
            }

            override suspend fun resolvePlayback(
                request: com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolveRequest
            ): com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun getPlaylists(): List<com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse> {
                throw CancellationException("cancelled profile")
            }

            override suspend fun createPlaylist(request: com.paulolevill.listen.mobile.data.remote.dto.CreatePlaylistRequest): com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun getPlaylist(id: String): com.paulolevill.listen.mobile.data.remote.dto.PlaylistDetailResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun updatePlaylist(id: String, request: com.paulolevill.listen.mobile.data.remote.dto.UpdatePlaylistRequest): com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun deletePlaylist(id: String) {
                throw CancellationException("cancelled profile")
            }

            override suspend fun uploadPlaylistCover(
                id: String,
                file: okhttp3.MultipartBody.Part
            ): com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun deletePlaylistCover(id: String): com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun searchUsers(query: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserSearchResponse = throw CancellationException("cancelled profile")
            override suspend fun getPublicUser(username: String): com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse = throw CancellationException("cancelled profile")
            override suspend fun getPublicUserLikes(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.PublicProfileTrackPageResponse = throw CancellationException("cancelled profile")
            override suspend fun getPublicUserPlaylists(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.PublicProfilePlaylistPageResponse = throw CancellationException("cancelled profile")
            override suspend fun getUserFollowers(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserListResponse = throw CancellationException("cancelled profile")
            override suspend fun getUserFollowing(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserListResponse = throw CancellationException("cancelled profile")
            override suspend fun getUserFollowStatus(username: String): com.paulolevill.listen.mobile.data.remote.dto.UserFollowStatusResponse = throw CancellationException("cancelled profile")
            override suspend fun followUser(username: String) = throw CancellationException("cancelled profile")
            override suspend fun unfollowUser(username: String) = throw CancellationException("cancelled profile")

            override suspend fun addPlaylistTrack(id: String, track: com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack): com.paulolevill.listen.mobile.data.remote.dto.PlaylistTrackAddResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun reorderPlaylistTracks(id: String, request: com.paulolevill.listen.mobile.data.remote.dto.ReorderPlaylistTracksRequest) {
                throw CancellationException("cancelled profile")
            }

            override suspend fun removePlaylistTrack(id: String, provider: String, externalId: String) {
                throw CancellationException("cancelled profile")
            }

            override suspend fun getPublicPlaylists(username: String, offset: Int?, limit: Int?): com.paulolevill.listen.mobile.data.remote.dto.PublicPlaylistPageResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun register(request: com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun login(request: com.paulolevill.listen.mobile.data.remote.dto.LoginRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun loginWithGoogle(request: com.paulolevill.listen.mobile.data.remote.dto.GoogleLoginRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun getMe(): com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse {
                throw CancellationException("cancelled profile")
            }

            override suspend fun getLyrics(
                title: String,
                artist: String,
                durationSeconds: Int?
            ): com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse {
                throw CancellationException("cancelled profile")
            }
        }

        val repository = CatalogArtistRepository(cancellingApi)

        try {
            repository.loadArtistProfileUiState("Eminem")
            fail("Expected CancellationException to be thrown")
        } catch (e: CancellationException) {
            assertEquals("cancelled profile", e.message)
        }
    }

    @Test
    fun loadArtistProfileUiState_propagatesCancellationFromDiscography() = runTest {
        val cancellingApi = object : ListenApi {
            override suspend fun getHealth(): com.paulolevill.listen.mobile.data.remote.dto.HealthResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun searchOverview(query: String): com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getArtistProfile(name: String): ArtistProfileResponse {
                return ArtistProfileResponse(name = "Eminem")
            }

            override suspend fun getArtistAlbums(name: String): List<RecommendedAlbumResponse> {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getAlbumTracks(provider: String, albumId: String, artist: String, album: String): com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun resolveAlbumTracks(
                artist: String,
                album: String
            ): com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getTrending(): List<com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack> {
                throw CancellationException("cancelled discography")
            }

            override suspend fun resolvePlayback(
                request: com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolveRequest
            ): com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getPlaylists(): List<com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse> {
                throw CancellationException("cancelled discography")
            }

            override suspend fun createPlaylist(request: com.paulolevill.listen.mobile.data.remote.dto.CreatePlaylistRequest): com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getPlaylist(id: String): com.paulolevill.listen.mobile.data.remote.dto.PlaylistDetailResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun updatePlaylist(id: String, request: com.paulolevill.listen.mobile.data.remote.dto.UpdatePlaylistRequest): com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun deletePlaylist(id: String) {
                throw CancellationException("cancelled discography")
            }

            override suspend fun uploadPlaylistCover(
                id: String,
                file: okhttp3.MultipartBody.Part
            ): com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun deletePlaylistCover(id: String): com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun searchUsers(query: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserSearchResponse = throw CancellationException("cancelled discography")
            override suspend fun getPublicUser(username: String): com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse = throw CancellationException("cancelled discography")
            override suspend fun getPublicUserLikes(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.PublicProfileTrackPageResponse = throw CancellationException("cancelled discography")
            override suspend fun getPublicUserPlaylists(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.PublicProfilePlaylistPageResponse = throw CancellationException("cancelled discography")
            override suspend fun getUserFollowers(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserListResponse = throw CancellationException("cancelled discography")
            override suspend fun getUserFollowing(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserListResponse = throw CancellationException("cancelled discography")
            override suspend fun getUserFollowStatus(username: String): com.paulolevill.listen.mobile.data.remote.dto.UserFollowStatusResponse = throw CancellationException("cancelled discography")
            override suspend fun followUser(username: String) = throw CancellationException("cancelled discography")
            override suspend fun unfollowUser(username: String) = throw CancellationException("cancelled discography")

            override suspend fun addPlaylistTrack(id: String, track: com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack): com.paulolevill.listen.mobile.data.remote.dto.PlaylistTrackAddResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun reorderPlaylistTracks(id: String, request: com.paulolevill.listen.mobile.data.remote.dto.ReorderPlaylistTracksRequest) {
                throw CancellationException("cancelled discography")
            }

            override suspend fun removePlaylistTrack(id: String, provider: String, externalId: String) {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getPublicPlaylists(username: String, offset: Int?, limit: Int?): com.paulolevill.listen.mobile.data.remote.dto.PublicPlaylistPageResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun register(request: com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun login(request: com.paulolevill.listen.mobile.data.remote.dto.LoginRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun loginWithGoogle(request: com.paulolevill.listen.mobile.data.remote.dto.GoogleLoginRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getMe(): com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getLyrics(
                title: String,
                artist: String,
                durationSeconds: Int?
            ): com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse {
                throw CancellationException("cancelled discography")
            }
        }

        val repository = CatalogArtistRepository(cancellingApi)

        try {
            repository.loadArtistProfileUiState("Eminem")
            fail("Expected CancellationException to be thrown")
        } catch (e: CancellationException) {
            assertEquals("cancelled discography", e.message)
        }
    }

    @Test
    fun loadArtistDiscographyUiState_propagatesCancellation() = runTest {
        val cancellingApi = object : ListenApi {
            override suspend fun getHealth(): com.paulolevill.listen.mobile.data.remote.dto.HealthResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun searchOverview(query: String): com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getArtistProfile(name: String): ArtistProfileResponse {
                return ArtistProfileResponse(name = "Eminem")
            }

            override suspend fun getArtistAlbums(name: String): List<RecommendedAlbumResponse> {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getAlbumTracks(provider: String, albumId: String, artist: String, album: String): com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun resolveAlbumTracks(
                artist: String,
                album: String
            ): com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getTrending(): List<com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack> {
                throw CancellationException("cancelled discography")
            }

            override suspend fun resolvePlayback(
                request: com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolveRequest
            ): com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getPlaylists(): List<com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse> {
                throw CancellationException("cancelled discography")
            }

            override suspend fun createPlaylist(request: com.paulolevill.listen.mobile.data.remote.dto.CreatePlaylistRequest): com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getPlaylist(id: String): com.paulolevill.listen.mobile.data.remote.dto.PlaylistDetailResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun updatePlaylist(id: String, request: com.paulolevill.listen.mobile.data.remote.dto.UpdatePlaylistRequest): com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun deletePlaylist(id: String) {
                throw CancellationException("cancelled discography")
            }

            override suspend fun uploadPlaylistCover(
                id: String,
                file: okhttp3.MultipartBody.Part
            ): com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun deletePlaylistCover(id: String): com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun searchUsers(query: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserSearchResponse = throw CancellationException("cancelled discography")
            override suspend fun getPublicUser(username: String): com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse = throw CancellationException("cancelled discography")
            override suspend fun getPublicUserLikes(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.PublicProfileTrackPageResponse = throw CancellationException("cancelled discography")
            override suspend fun getPublicUserPlaylists(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.PublicProfilePlaylistPageResponse = throw CancellationException("cancelled discography")
            override suspend fun getUserFollowers(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserListResponse = throw CancellationException("cancelled discography")
            override suspend fun getUserFollowing(username: String, offset: Int, limit: Int): com.paulolevill.listen.mobile.data.remote.dto.UserListResponse = throw CancellationException("cancelled discography")
            override suspend fun getUserFollowStatus(username: String): com.paulolevill.listen.mobile.data.remote.dto.UserFollowStatusResponse = throw CancellationException("cancelled discography")
            override suspend fun followUser(username: String) = throw CancellationException("cancelled discography")
            override suspend fun unfollowUser(username: String) = throw CancellationException("cancelled discography")

            override suspend fun addPlaylistTrack(id: String, track: com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack): com.paulolevill.listen.mobile.data.remote.dto.PlaylistTrackAddResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun reorderPlaylistTracks(id: String, request: com.paulolevill.listen.mobile.data.remote.dto.ReorderPlaylistTracksRequest) {
                throw CancellationException("cancelled discography")
            }

            override suspend fun removePlaylistTrack(id: String, provider: String, externalId: String) {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getPublicPlaylists(username: String, offset: Int?, limit: Int?): com.paulolevill.listen.mobile.data.remote.dto.PublicPlaylistPageResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun register(request: com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun login(request: com.paulolevill.listen.mobile.data.remote.dto.LoginRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun loginWithGoogle(request: com.paulolevill.listen.mobile.data.remote.dto.GoogleLoginRequest): com.paulolevill.listen.mobile.data.remote.dto.AuthResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getMe(): com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse {
                throw CancellationException("cancelled discography")
            }

            override suspend fun getLyrics(
                title: String,
                artist: String,
                durationSeconds: Int?
            ): com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse {
                throw CancellationException("cancelled discography")
            }
        }

        val repository = CatalogArtistRepository(cancellingApi)

        try {
            repository.loadArtistDiscographyUiState("Eminem")
            fail("Expected CancellationException to be thrown")
        } catch (e: CancellationException) {
            assertEquals("cancelled discography", e.message)
        }
    }

    @Test
    fun artistProfileStateTypesHoldOnlyNecessaryData() {
        val track = YouTubeCatalogTrack(
            provider = "youtube",
            externalId = "t1",
            title = "Song",
            artist = "Eminem",
            album = "",
            durationSeconds = 120,
            artworkUrl = "",
            streamUrl = "https://host/stream/t1"
        )
        val album = RecommendedAlbumResponse(
            id = "alb1",
            title = "Infinite",
            artist = "Eminem",
            artworkUrl = "",
            trackCount = 0,
            tracks = listOf(track),
            sourceProvider = null,
            sourceAlbumId = null,
            tracksLoaded = false
        )
        val artist = ArtistCardDto(
            id = "r1",
            name = "D12",
            subtitle = "Artista",
            avatarUrl = ""
        )
        val profile = ArtistProfileResponse(
            name = "Eminem",
            subtitle = "Artista",
            bannerUrl = "",
            avatarUrl = "",
            topTracks = listOf(track),
            albums = emptyList(),
            singles = emptyList(),
            libraryTracks = emptyList(),
            relatedArtists = listOf(artist)
        )

        val state: ArtistProfileUiState = ArtistProfileUiState.ProfileLoaded(
            profile = profile,
            discography = DiscographyUiState.Success(listOf(album))
        )

        assertTrue(state is ArtistProfileUiState.ProfileLoaded)
        val loaded = state as ArtistProfileUiState.ProfileLoaded
        assertEquals("Eminem", loaded.profile.name)
        assertEquals(1, loaded.profile.topTracks.size)
        assertEquals("D12", loaded.profile.relatedArtists.single().name)
        assertEquals("alb1", (loaded.discography as DiscographyUiState.Success).albums.single().id)
    }

    private fun profileJson(name: String, albumsJson: String = "[]"): String {
        return """
        {
          "name":"$name",
          "subtitle":"Artista",
          "bannerUrl":"",
          "avatarUrl":"",
          "topTracks":[],
          "albums":$albumsJson,
          "singles":[],
          "libraryTracks":[],
          "relatedArtists":[]
        }
        """.trimIndent()
    }
}
