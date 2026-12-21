package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class ArtistCardDto(
    val id: String,
    val name: String,
    val subtitle: String = "",
    val avatarUrl: String = ""
)
