package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class ReorderPlaylistTracksRequest(
    val tracks: List<TrackKeyDto> = emptyList()
)

@Serializable
data class TrackKeyDto(
    val provider: String,
    val externalId: String
)