package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class PlaylistSummaryResponse(
    val id: String,
    val name: String,
    val description: String? = null,
    val trackCount: Int = 0,
    val coverUrl: String? = null,
    val customCoverUrl: String? = null,
    val updatedAtUtc: String = ""
)