package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse

class CatalogArtistRepository(
    private val api: ListenApi = ApiClient.api
) {

    suspend fun getArtistProfile(name: String): ApiResult<ArtistProfileResponse> {
        return ApiClient.safeApiCall { api.getArtistProfile(name) }
    }

    suspend fun getArtistAlbums(name: String): ApiResult<List<RecommendedAlbumResponse>> {
        return ApiClient.safeApiCall { api.getArtistAlbums(name) }
    }
}
