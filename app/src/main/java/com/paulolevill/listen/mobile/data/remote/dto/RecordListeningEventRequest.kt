package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class RecordListeningEventRequest(
    val track: YouTubeCatalogTrack,
    val listenedSeconds: Int,
    val totalSeconds: Int,
    val completed: Boolean,
    val skippedEarly: Boolean
)
