package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse

class TrackLyricsRepository(
    private val api: ListenApi = ApiClient.api
) {

    suspend fun getLyrics(
        title: String,
        artist: String,
        durationSeconds: Int? = null
    ): ApiResult<TrackLyricsResponse> {
        return ApiClient.safeApiCall {
            api.getLyrics(
                title = title,
                artist = artist,
                durationSeconds = durationSeconds
            )
        }
    }
}
