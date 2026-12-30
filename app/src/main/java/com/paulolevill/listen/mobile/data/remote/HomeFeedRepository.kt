package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.AlbumLikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.LikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecordListeningEventRequest
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack

class HomeFeedRepository(
    private val api: HomeApi = ApiClient.homeApi,
    private val trendingRepository: CatalogHomeRepository = CatalogHomeRepository()
) {
    suspend fun loadRecommendations(): ApiResult<RecommendationsResponse> =
        ApiClient.safeApiCall { api.getHomeRecommendations() }

    suspend fun loadLikedTracks(): ApiResult<List<YouTubeCatalogTrack>> =
        ApiClient.safeApiCall { api.getLikedTracks() }

    suspend fun loadListeningHistory(): ApiResult<List<YouTubeCatalogTrack>> =
        ApiClient.safeApiCall { api.getListeningHistory() }

    suspend fun loadTrending(): ApiResult<List<YouTubeCatalogTrack>> =
        trendingRepository.getTrending()

    suspend fun toggleLike(track: YouTubeCatalogTrack): ApiResult<LikeToggleResponse> =
        ApiClient.safeApiCall { api.toggleLike(track) }

    suspend fun loadLikedAlbums(): ApiResult<List<RecommendedAlbumResponse>> =
        ApiClient.safeApiCall { api.getLikedAlbums() }

    suspend fun toggleLikedAlbum(album: RecommendedAlbumResponse): ApiResult<AlbumLikeToggleResponse> =
        ApiClient.safeApiCall { api.toggleLikedAlbum(album) }

    suspend fun recordListeningEvent(
        track: YouTubeCatalogTrack,
        listenedSeconds: Int,
        totalSeconds: Int,
        completed: Boolean,
        skippedEarly: Boolean
    ): ApiResult<Unit> = ApiClient.safeApiCall {
        api.recordListeningEvent(
            RecordListeningEventRequest(
                track = track,
                listenedSeconds = listenedSeconds,
                totalSeconds = totalSeconds,
                completed = completed,
                skippedEarly = skippedEarly
            )
        )
    }

    suspend fun recordListeningHistory(track: YouTubeCatalogTrack): ApiResult<Unit> =
        ApiClient.safeApiCall { api.recordListeningHistory(track) }

    suspend fun recordSearch(query: String): ApiResult<Unit> =
        ApiClient.safeApiCall { api.recordSearch(com.paulolevill.listen.mobile.data.remote.dto.SearchQueryLogRequest(query)) }
}
