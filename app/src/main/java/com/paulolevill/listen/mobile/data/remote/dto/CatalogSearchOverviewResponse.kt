package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class CatalogSearchOverviewResponse(
    val query: String = "",
    val artists: List<ArtistCardDto> = emptyList(),
    val albums: List<RecommendedAlbumResponse> = emptyList(),
    val tracks: List<YouTubeCatalogTrack> = emptyList()
)
