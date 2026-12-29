package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse

class CatalogAlbumRepository(
    private val api: ListenApi = ApiClient.api
) {

    suspend fun getAlbumTracks(
        provider: String,
        albumId: String,
        artist: String,
        album: String
    ): ApiResult<AlbumTracklistResponse> {
        return ApiClient.safeApiCall { api.getAlbumTracks(provider, albumId, artist, album) }
    }

    suspend fun resolveAlbumTracks(
        artist: String,
        album: String
    ): ApiResult<AlbumTracklistResponse> {
        return ApiClient.safeApiCall { api.resolveAlbumTracks(artist, album) }
    }
}
