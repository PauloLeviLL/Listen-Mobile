package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class AlbumLikeToggleResponse(
    val id: String,
    val provider: String,
    val externalId: String,
    val isLiked: Boolean
)
