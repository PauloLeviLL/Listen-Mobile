package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class RecommendationsResponse(
    val shelves: List<RecommendationShelfResponse> = emptyList(),
    val albums: List<RecommendedAlbumResponse> = emptyList(),
    val artists: List<ArtistCardDto> = emptyList()
)
