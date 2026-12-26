package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

/** Resposta de `GET /api/recommendations/track` (Track Radio). */
@Serializable
data class TrackRadioResponse(
    val seed: YouTubeCatalogTrack,
    val recommendations: List<YouTubeCatalogTrack> = emptyList(),
    val count: Int = 0,
    val hasMore: Boolean = false,
    val source: String = "",
    val reason: String = "",
    val sessionId: String = "",
    val hasCandidatesToProcess: Boolean = false,
    val temporarilyUnavailable: Boolean = false
)
