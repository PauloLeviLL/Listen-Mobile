package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class PlaybackResolveRequest(
    val provider: String,
    val externalId: String,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationSeconds: Double? = null,
    val streamUrl: String? = null
)

@Serializable
data class PlaybackResolutionResponse(
    val provider: String,
    val externalId: String,
    val available: Boolean,
    val modality: String,
    val streamUrl: String? = null,
    val embedVideoId: String? = null,
    val expiresAtUtc: String? = null,
    val reason: String? = null
)
