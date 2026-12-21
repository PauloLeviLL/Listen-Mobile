package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class YouTubeCatalogTrack(
    val provider: String,
    val externalId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSeconds: Int = 0,
    val artworkUrl: String = "",
    val streamUrl: String = "",
    val trackNumber: Int? = null
)
