package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.ListenApi
import com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse
import com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.AuthResponse
import com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse
import com.paulolevill.listen.mobile.data.remote.dto.CreatePlaylistRequest
import com.paulolevill.listen.mobile.data.remote.dto.GoogleLoginRequest
import com.paulolevill.listen.mobile.data.remote.dto.HealthResponse
import com.paulolevill.listen.mobile.data.remote.dto.LoginRequest
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistDetailResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicProfilePlaylistPageResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicProfileTrackPageResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserFollowStatusResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserListResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserSearchResponse
import okhttp3.MultipartBody
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistTrackAddResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolveRequest
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicPlaylistPageResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest
import com.paulolevill.listen.mobile.data.remote.dto.ReorderPlaylistTracksRequest
import com.paulolevill.listen.mobile.data.remote.dto.UpdatePlaylistRequest
import com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack

internal fun testUserProfile(): UserProfileResponse = UserProfileResponse(
    id = "user-1",
    username = "paulo",
    name = "Paulo Levi",
    displayName = "Paulo",
    email = "paulo@listen.com",
    hasPassword = true
)

internal fun testAuthResponse(
    token: String = "jwt-123",
    expiresAtUtc: String = "2099-01-15T10:30:00Z",
    user: UserProfileResponse = testUserProfile()
): AuthResponse = AuthResponse(
    accessToken = token,
    expiresAtUtc = expiresAtUtc,
    user = user
)

internal class FakeListenApi(
    @Volatile var loginResponse: AuthResponse = testAuthResponse(),
    @Volatile var registerResponse: AuthResponse = testAuthResponse(),
    @Volatile var googleLoginResponse: AuthResponse = testAuthResponse()
) : ListenApi {

    @Volatile
    var onLogin: (suspend () -> Unit)? = null

    @Volatile
    var onRegister: (suspend () -> Unit)? = null

    @Volatile
    var onGoogleLogin: (suspend () -> Unit)? = null

    @Volatile
    var loginHandler: (suspend (LoginRequest) -> AuthResponse)? = null

    @Volatile
    var registerHandler: (suspend (RegisterRequest) -> AuthResponse)? = null

    @Volatile
    var googleLoginHandler: (suspend (GoogleLoginRequest) -> AuthResponse)? = null

    override suspend fun login(request: LoginRequest): AuthResponse {
        onLogin?.invoke()
        return loginHandler?.invoke(request) ?: loginResponse
    }

    override suspend fun register(request: RegisterRequest): AuthResponse {
        onRegister?.invoke()
        return registerHandler?.invoke(request) ?: registerResponse
    }

    override suspend fun loginWithGoogle(request: GoogleLoginRequest): AuthResponse {
        onGoogleLogin?.invoke()
        return googleLoginHandler?.invoke(request) ?: googleLoginResponse
    }

    override suspend fun getHealth(): HealthResponse = unsupported()

    override suspend fun searchOverview(query: String): CatalogSearchOverviewResponse = unsupported()

    override suspend fun getArtistProfile(name: String): ArtistProfileResponse = unsupported()

    override suspend fun getArtistAlbums(name: String): List<RecommendedAlbumResponse> = unsupported()

    override suspend fun getAlbumTracks(
        provider: String,
        albumId: String,
        artist: String,
        album: String
    ): AlbumTracklistResponse = unsupported()

    override suspend fun resolveAlbumTracks(
        artist: String,
        album: String
    ): AlbumTracklistResponse = unsupported()

    override suspend fun getTrending(): List<YouTubeCatalogTrack> = unsupported()

    override suspend fun getLyrics(
        title: String,
        artist: String,
        durationSeconds: Int?
    ): TrackLyricsResponse = unsupported()

    override suspend fun resolvePlayback(
        request: PlaybackResolveRequest
    ): PlaybackResolutionResponse = unsupported()

    override suspend fun getPlaylists(): List<PlaylistSummaryResponse> = unsupported()

    override suspend fun createPlaylist(request: CreatePlaylistRequest): PlaylistSummaryResponse =
        unsupported()

    override suspend fun getPlaylist(id: String): PlaylistDetailResponse = unsupported()

    override suspend fun updatePlaylist(
        id: String,
        request: UpdatePlaylistRequest
    ): PlaylistSummaryResponse = unsupported()

    override suspend fun deletePlaylist(id: String) = unsupported()

    override suspend fun uploadPlaylistCover(
        id: String,
        file: MultipartBody.Part
    ): PlaylistCoverResponse = unsupported()

    override suspend fun deletePlaylistCover(id: String): PlaylistCoverResponse = unsupported()

    override suspend fun searchUsers(query: String, offset: Int, limit: Int): UserSearchResponse = unsupported()

    override suspend fun getPublicUser(username: String): PublicUserResponse = unsupported()

    override suspend fun getPublicUserLikes(username: String, offset: Int, limit: Int): PublicProfileTrackPageResponse = unsupported()

    override suspend fun getPublicUserPlaylists(username: String, offset: Int, limit: Int): PublicProfilePlaylistPageResponse = unsupported()

    override suspend fun getUserFollowers(username: String, offset: Int, limit: Int): UserListResponse = unsupported()

    override suspend fun getUserFollowing(username: String, offset: Int, limit: Int): UserListResponse = unsupported()

    override suspend fun getUserFollowStatus(username: String): UserFollowStatusResponse = unsupported()

    override suspend fun followUser(username: String) = unsupported()

    override suspend fun unfollowUser(username: String) = unsupported()

    override suspend fun addPlaylistTrack(
        id: String,
        track: YouTubeCatalogTrack
    ): PlaylistTrackAddResponse = unsupported()

    override suspend fun reorderPlaylistTracks(
        id: String,
        request: ReorderPlaylistTracksRequest
    ) = unsupported()

    override suspend fun removePlaylistTrack(
        id: String,
        provider: String,
        externalId: String
    ) = unsupported()

    override suspend fun getPublicPlaylists(
        username: String,
        offset: Int?,
        limit: Int?
    ): PublicPlaylistPageResponse = unsupported()

    override suspend fun getMe(): UserProfileResponse = unsupported()

    private fun unsupported(): Nothing =
        throw UnsupportedOperationException("Operação não usada no teste.")
}
