package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class PlaylistTrackAddResponse(
    val playlistId: String,
    val externalId: String
)