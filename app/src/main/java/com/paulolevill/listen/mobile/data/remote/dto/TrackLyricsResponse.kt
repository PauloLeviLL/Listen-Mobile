package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class LyricLineDto(
    val timeSeconds: Double? = null,
    val text: String
)

@Serializable
data class TrackLyricsResponse(
    val found: Boolean = false,
    val synced: Boolean = false,
    val lines: List<LyricLineDto> = emptyList()
)
