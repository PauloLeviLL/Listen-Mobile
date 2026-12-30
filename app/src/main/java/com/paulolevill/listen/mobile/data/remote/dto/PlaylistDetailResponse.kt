package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class PlaylistDetailResponse(
    val id: String,
    val name: String,
    val description: String? = null,
    val updatedAtUtc: String = "",
    val tracks: List<YouTubeCatalogTrack> = emptyList(),
    val customCoverUrl: String? = null,
    val coverUrl: String? = null
)