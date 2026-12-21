package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse
import com.paulolevill.listen.mobile.data.remote.dto.HealthResponse
import retrofit2.http.GET
import retrofit2.http.Query

interface ListenApi {

    @GET("health")
    suspend fun getHealth(): HealthResponse

    @GET("api/catalog/search/overview")
    suspend fun searchOverview(
        @Query("q") query: String
    ): CatalogSearchOverviewResponse
}
