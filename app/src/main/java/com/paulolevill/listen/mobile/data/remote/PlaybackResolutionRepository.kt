package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolveRequest
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse

class PlaybackResolutionRepository(
    private val api: ListenApi = ApiClient.api
) {
    suspend fun resolvePlayback(
        request: PlaybackResolveRequest
    ): ApiResult<PlaybackResolutionResponse> =
        ApiClient.safeApiCall { api.resolvePlayback(request) }
}
