package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class UpdatePlaylistRequest(
    val name: String,
    val description: String? = null,
    val isPublic: Boolean? = null
)