package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.TrackRadioResponse

/** Fonte de recomendações por faixa de referência, sem vínculo com texto de pesquisa. */
fun interface TrackRecommendationsSource {
    suspend fun getTrackRecommendations(
        provider: String,
        externalId: String,
        limit: Int,
        exclude: List<String>,
        sessionId: String?
    ): ApiResult<TrackRadioResponse>
}

class TrackRecommendationsRepository(
    private val api: TrackRecommendationsApi = ApiClient.recommendationsApi
) : TrackRecommendationsSource {

    override suspend fun getTrackRecommendations(
        provider: String,
        externalId: String,
        limit: Int,
        exclude: List<String>,
        sessionId: String?
    ): ApiResult<TrackRadioResponse> = ApiClient.safeApiCall {
        api.getTrackRecommendations(
            provider = provider,
            externalId = externalId,
            limit = limit,
            exclude = exclude.takeIf { it.isNotEmpty() }?.joinToString(","),
            sessionId = sessionId
        )
    }
}
