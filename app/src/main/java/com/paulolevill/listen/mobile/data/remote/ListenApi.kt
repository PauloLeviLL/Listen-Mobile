package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse
import com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse
import com.paulolevill.listen.mobile.data.remote.dto.HealthResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import retrofit2.http.GET
import retrofit2.http.Path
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

    @GET("api/catalog/trending")
    suspend fun getTrending(): List<YouTubeCatalogTrack>
}
