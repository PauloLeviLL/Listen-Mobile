package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.AlbumLikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.LikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlayedPlaylistResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecordListeningEventRequest
import com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest
import com.paulolevill.listen.mobile.data.remote.dto.SearchQueryLogRequest
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

interface HomeApi {
    @GET("api/recommendations/")
    suspend fun getHomeRecommendations(): RecommendationsResponse

    @GET("api/library/likes")
    suspend fun getLikedTracks(): List<YouTubeCatalogTrack>

    @GET("api/library/history")
    suspend fun getListeningHistory(): List<YouTubeCatalogTrack>

    @POST("api/recommendations/events")
    suspend fun recordListeningEvent(
        @Body request: RecordListeningEventRequest
    )

    @POST("api/recommendations/exposures")
    suspend fun recordRecommendationExposures(
        @Body request: RecordRecommendationExposuresRequest,
        @Header("Authorization") authorization: String? = null
    ): Response<Unit>

    @POST("api/library/history")
    suspend fun recordListeningHistory(
        @Body track: YouTubeCatalogTrack
    )

    @GET("api/library/history/playlists")
    suspend fun getPlayedPlaylists(): List<PlayedPlaylistResponse>

    @POST("api/library/history/playlists/{playlistId}")
    suspend fun recordPlaylistPlay(
        @Path("playlistId") playlistId: String
    )

    @POST("api/library/likes")
    suspend fun toggleLike(
        @Body track: YouTubeCatalogTrack
    ): LikeToggleResponse

    @GET("api/library/likes/albums")
    suspend fun getLikedAlbums(): List<RecommendedAlbumResponse>

    @POST("api/library/likes/albums")
    suspend fun toggleLikedAlbum(
        @Body album: RecommendedAlbumResponse
    ): AlbumLikeToggleResponse

    @POST("api/library/searches")
    suspend fun recordSearch(
        @Body request: SearchQueryLogRequest
    )
}
