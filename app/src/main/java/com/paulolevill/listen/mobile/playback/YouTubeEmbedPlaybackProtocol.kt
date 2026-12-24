package com.paulolevill.listen.mobile.playback

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

internal data class YouTubeEmbedPlayerEvent(
    val kind: String,
    val generation: Long = 0L,
    val mediaId: String? = null,
    val videoId: String? = null,
    val value: Int? = null
)

/** Rejects events and commands that do not belong to the current visible player session. */
internal class YouTubeEmbedEventGate {
    var isReady: Boolean = false
        private set
    var isReleased: Boolean = false
        private set
    var generation: Long = 0L
        private set
    var track: YouTubeEmbedTrack? = null
        private set

    fun beginInitialization() {
        isReleased = false
        isReady = false
        track = null
        generation += 1L
    }

    fun markReady(): Boolean {
        if (isReleased) return false
        isReady = true
        return true
    }

    fun beginTrack(next: YouTubeEmbedTrack): Long {
        check(!isReleased) { "O adaptador do YouTube foi liberado." }
        check(isReady) { "O player do YouTube ainda não está pronto." }
        generation += 1L
        track = next
        return generation
    }

    fun accepts(event: YouTubeEmbedPlayerEvent): Boolean {
        val current = track ?: return false
        return !isReleased && isReady &&
            event.generation == generation &&
            event.mediaId == current.mediaId &&
            event.videoId == current.videoId
    }

    fun canSendCommand(): Boolean = isReady && !isReleased

    fun release() {
        isReleased = true
        isReady = false
        track = null
        generation += 1L
    }
}

internal sealed interface YouTubeEmbedInitializationResult {
    data object Ready : YouTubeEmbedInitializationResult
    data class Failed(val error: YouTubeEmbedPlaybackError) : YouTubeEmbedInitializationResult
    data object TimedOut : YouTubeEmbedInitializationResult
}

internal suspend fun awaitYouTubeEmbedInitialization(
    state: StateFlow<YouTubeEmbedPlaybackState>,
    timeoutMs: Long
): YouTubeEmbedInitializationResult {
    val completed = withTimeoutOrNull(timeoutMs) {
        state.first { it.status == YouTubeEmbedPlaybackStatus.READY || it.error != null }
    } ?: return YouTubeEmbedInitializationResult.TimedOut

    val error = completed.error
    return if (error == null && completed.status == YouTubeEmbedPlaybackStatus.READY) {
        YouTubeEmbedInitializationResult.Ready
    } else {
        YouTubeEmbedInitializationResult.Failed(
            error ?: YouTubeEmbedPlaybackError(YouTubeEmbedPlaybackErrorKind.INITIALIZATION_FAILED)
        )
    }
}
