package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.TrackRadioResponse
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * Endpoint autenticado de Track Radio.
 *
 * O header `Authorization` e o tratamento de sessão expirada são aplicados pelo
 * mesmo OkHttp de [ApiClient] usado por [ListenApi].
 */
interface TrackRecommendationsApi {

    @GET("api/recommendations/track")
    suspend fun getTrackRecommendations(
        @Query("provider") provider: String,
        @Query("externalId") externalId: String,
        @Query("limit") limit: Int,
        @Query("exclude") exclude: String?,
        @Query("sessionId") sessionId: String?
    ): TrackRadioResponse
}
