package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class RecommendedAlbumResponse(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String = "",
    val trackCount: Int = 0,
    val tracks: List<YouTubeCatalogTrack> = emptyList(),
    val sourceProvider: String? = null,
    val sourceAlbumId: String? = null,
    val tracksLoaded: Boolean = false
)
