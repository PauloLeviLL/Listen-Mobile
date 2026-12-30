package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class PlaylistCoverResponse(
    val playlistId: String,
    val customCoverUrl: String? = null,
    val coverUrl: String? = null,
    val updatedAtUtc: String = ""
)
