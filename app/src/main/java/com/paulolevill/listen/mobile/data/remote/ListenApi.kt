package com.paulolevill.listen.mobile.data.remote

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
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistTrackAddResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolveRequest
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicPlaylistPageResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicProfilePlaylistPageResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicProfileTrackPageResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.RegisterRequest
import com.paulolevill.listen.mobile.data.remote.dto.ReorderPlaylistTracksRequest
import com.paulolevill.listen.mobile.data.remote.dto.UpdatePlaylistRequest
import com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserFollowStatusResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserListResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserSearchResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import okhttp3.MultipartBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Query

interface ListenApi {

    @GET("health")
    suspend fun getHealth(): HealthResponse

    @GET("api/catalog/search/overview")
    suspend fun searchOverview(
        @Query("q") query: String
    ): CatalogSearchOverviewResponse

    @GET("api/catalog/artist/{name}")
    suspend fun getArtistProfile(
        @Path("name") name: String
    ): ArtistProfileResponse

    @GET("api/catalog/artist/{name}/albums")
    suspend fun getArtistAlbums(
        @Path("name") name: String
    ): List<RecommendedAlbumResponse>

    @GET("api/catalog/albums/{provider}/{albumId}/tracks")
    suspend fun getAlbumTracks(
        @Path("provider") provider: String,
        @Path("albumId") albumId: String,
        @Query("artist") artist: String,
        @Query("album") album: String
    ): AlbumTracklistResponse

    @GET("api/catalog/albums/resolve-tracks")
    suspend fun resolveAlbumTracks(
        @Query("artist") artist: String,
        @Query("album") album: String
    ): AlbumTracklistResponse

    @GET("api/catalog/trending")
    suspend fun getTrending(): List<YouTubeCatalogTrack>

    @GET("api/catalog/lyrics")
    suspend fun getLyrics(
        @Query("title") title: String,
        @Query("artist") artist: String,
        @Query("durationSeconds") durationSeconds: Int? = null
    ): TrackLyricsResponse

    @POST("api/playback/resolve")
    suspend fun resolvePlayback(
        @Body request: PlaybackResolveRequest
    ): PlaybackResolutionResponse

    @GET("api/playlists")
    suspend fun getPlaylists(): List<PlaylistSummaryResponse>

    @POST("api/playlists")
    suspend fun createPlaylist(
        @Body request: CreatePlaylistRequest
    ): PlaylistSummaryResponse

    @GET("api/playlists/{id}")
    suspend fun getPlaylist(
        @Path("id") id: String
    ): PlaylistDetailResponse

    @PATCH("api/playlists/{id}")
    suspend fun updatePlaylist(
        @Path("id") id: String,
        @Body request: UpdatePlaylistRequest
    ): PlaylistSummaryResponse

    @DELETE("api/playlists/{id}")
    suspend fun deletePlaylist(
        @Path("id") id: String
    )

    @Multipart
    @PUT("api/playlists/{id}/cover")
    suspend fun uploadPlaylistCover(
        @Path("id") id: String,
        @Part file: MultipartBody.Part
    ): PlaylistCoverResponse

    @DELETE("api/playlists/{id}/cover")
    suspend fun deletePlaylistCover(
        @Path("id") id: String
    ): PlaylistCoverResponse

    @POST("api/playlists/{id}/tracks")
    suspend fun addPlaylistTrack(
        @Path("id") id: String,
        @Body track: YouTubeCatalogTrack
    ): PlaylistTrackAddResponse

    @PUT("api/playlists/{id}/tracks/reorder")
    suspend fun reorderPlaylistTracks(
        @Path("id") id: String,
        @Body request: ReorderPlaylistTracksRequest
    )

    @DELETE("api/playlists/{id}/tracks/{provider}/{externalId}")
    suspend fun removePlaylistTrack(
        @Path("id") id: String,
        @Path("provider") provider: String,
        @Path("externalId") externalId: String
    )

    @GET("api/users/{username}/playlists")
    suspend fun getPublicPlaylists(
        @Path("username") username: String,
        @Query("offset") offset: Int? = null,
        @Query("limit") limit: Int? = null
    ): PublicPlaylistPageResponse

    @GET("api/users/search")
    suspend fun searchUsers(
        @Query("q") query: String,
        @Query("offset") offset: Int = 0,
        @Query("limit") limit: Int = 20
    ): UserSearchResponse

    @GET("api/users/{username}")
    suspend fun getPublicUser(
        @Path("username") username: String
    ): PublicUserResponse

    @GET("api/users/{username}/likes")
    suspend fun getPublicUserLikes(
        @Path("username") username: String,
        @Query("offset") offset: Int = 0,
        @Query("limit") limit: Int = 20
    ): PublicProfileTrackPageResponse

    @GET("api/users/{username}/playlists")
    suspend fun getPublicUserPlaylists(
        @Path("username") username: String,
        @Query("offset") offset: Int = 0,
        @Query("limit") limit: Int = 20
    ): PublicProfilePlaylistPageResponse

    @GET("api/users/{username}/followers")
    suspend fun getUserFollowers(
        @Path("username") username: String,
        @Query("offset") offset: Int = 0,
        @Query("limit") limit: Int = 20
    ): UserListResponse

    @GET("api/users/{username}/following")
    suspend fun getUserFollowing(
        @Path("username") username: String,
        @Query("offset") offset: Int = 0,
        @Query("limit") limit: Int = 20
    ): UserListResponse

    @GET("api/users/{username}/follow")
    suspend fun getUserFollowStatus(
        @Path("username") username: String
    ): UserFollowStatusResponse

    @POST("api/users/{username}/follow")
    suspend fun followUser(
        @Path("username") username: String
    )

    @DELETE("api/users/{username}/follow")
    suspend fun unfollowUser(
        @Path("username") username: String
    )

    @POST("api/auth/register")
    suspend fun register(
        @Body request: RegisterRequest
    ): AuthResponse

    @POST("api/auth/login")
    suspend fun login(
        @Body request: LoginRequest
    ): AuthResponse

    @POST("api/auth/google")
    suspend fun loginWithGoogle(
        @Body request: GoogleLoginRequest
    ): AuthResponse

    @GET("api/auth/me")
    suspend fun getMe(): UserProfileResponse
}
