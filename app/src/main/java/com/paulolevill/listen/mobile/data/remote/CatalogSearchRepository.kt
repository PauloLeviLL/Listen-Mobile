package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse

class CatalogSearchRepository(
    private val api: ListenApi = ApiClient.api
) {

    suspend fun searchOverview(query: String): ApiResult<CatalogSearchOverviewResponse> {
        return ApiClient.safeApiCall { api.searchOverview(query) }
    }
}
