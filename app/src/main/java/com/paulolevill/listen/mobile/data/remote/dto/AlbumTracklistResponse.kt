package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class AlbumTracklistResponse(
    val status: String = "",
    val expectedTracks: Int = 0,
    val tracks: List<YouTubeCatalogTrack> = emptyList()
)
