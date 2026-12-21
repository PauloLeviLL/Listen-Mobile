package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class ArtistProfileResponse(
    val name: String = "",
    val subtitle: String = "",
    val bannerUrl: String = "",
    val avatarUrl: String = "",
    val topTracks: List<YouTubeCatalogTrack> = emptyList(),
    val albums: List<RecommendedAlbumResponse> = emptyList(),
    val singles: List<YouTubeCatalogTrack> = emptyList(),
    val libraryTracks: List<YouTubeCatalogTrack> = emptyList(),
    val relatedArtists: List<ArtistCardDto> = emptyList()
)
