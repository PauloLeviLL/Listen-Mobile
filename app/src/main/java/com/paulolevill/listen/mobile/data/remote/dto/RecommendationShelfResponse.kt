package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class RecommendationShelfResponse(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val tracks: List<YouTubeCatalogTrack> = emptyList()
)
