package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class LikeToggleResponse(
    val externalId: String,
    val isLiked: Boolean
)
