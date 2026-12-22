package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class PublicPlaylistPageResponse(
    val items: List<PlaylistSummaryResponse> = emptyList(),
    val offset: Int = 0,
    val limit: Int = 0,
    val totalCount: Int = 0
)