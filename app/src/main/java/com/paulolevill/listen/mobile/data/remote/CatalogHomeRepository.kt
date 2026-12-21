package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack

class CatalogHomeRepository(
    private val api: ListenApi = ApiClient.api
) {

    suspend fun getTrending(): ApiResult<List<YouTubeCatalogTrack>> {
        return ApiClient.safeApiCall { api.getTrending() }
    }
}
