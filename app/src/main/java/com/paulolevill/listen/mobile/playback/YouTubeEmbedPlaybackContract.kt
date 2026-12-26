package com.paulolevill.listen.mobile.playback

import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * Safe YouTube-specific playback identity and metadata. The legacy catalog stream URL is
 * intentionally excluded because this item is for the embedded player, never ExoPlayer.
 */
data class YouTubeEmbedTrack(
    val videoId: String,
    val provider: String,
    val externalId: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val artworkUrl: String?,
    val durationMs: Long?
) {
    /** Stable catalog identity, independent of the resolved YouTube video identifier. */
    val mediaId: String
        get() = "${provider.trim().lowercase(Locale.ROOT)}:${externalId.trim()}"
}

enum class YouTubeEmbedPlaybackStatus {
    UNINITIALIZED,
    INITIALIZING,
    READY,
    LOADING,
    PLAYING,
    PAUSED,
    BUFFERING,
    ENDED,
    ERROR,
    UNAVAILABLE,
    EMBED_DISABLED,
    PROGRAMMATIC_PLAYBACK_BLOCKED
}

enum class YouTubeEmbedPlaybackErrorKind {
    INVALID_VIDEO_ID,
    PLAYER_ERROR,
    VIDEO_UNAVAILABLE,
    EMBED_DISABLED,
    CLIENT_IDENTIFICATION_MISSING,
    PROGRAMMATIC_PLAYBACK_BLOCKED,
    INITIALIZATION_TIMEOUT,
    INITIALIZATION_FAILED,
    PAGE_LOAD_FAILED,
    NETWORK_UNAVAILABLE
}

data class YouTubeEmbedPlaybackError(
    val kind: YouTubeEmbedPlaybackErrorKind,
    val playerCode: Int? = null
) {
    val status: YouTubeEmbedPlaybackStatus
        get() = when (kind) {
            YouTubeEmbedPlaybackErrorKind.VIDEO_UNAVAILABLE ->
                YouTubeEmbedPlaybackStatus.UNAVAILABLE
            YouTubeEmbedPlaybackErrorKind.EMBED_DISABLED ->
                YouTubeEmbedPlaybackStatus.EMBED_DISABLED
            YouTubeEmbedPlaybackErrorKind.PROGRAMMATIC_PLAYBACK_BLOCKED ->
                YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED
            YouTubeEmbedPlaybackErrorKind.INVALID_VIDEO_ID,
            YouTubeEmbedPlaybackErrorKind.PLAYER_ERROR,
            YouTubeEmbedPlaybackErrorKind.CLIENT_IDENTIFICATION_MISSING,
            YouTubeEmbedPlaybackErrorKind.INITIALIZATION_TIMEOUT,
            YouTubeEmbedPlaybackErrorKind.INITIALIZATION_FAILED,
            YouTubeEmbedPlaybackErrorKind.PAGE_LOAD_FAILED,
            YouTubeEmbedPlaybackErrorKind.NETWORK_UNAVAILABLE ->
                YouTubeEmbedPlaybackStatus.ERROR
        }
}

data class YouTubeEmbedPlaybackState(
    val track: YouTubeEmbedTrack? = null,
    val status: YouTubeEmbedPlaybackStatus = YouTubeEmbedPlaybackStatus.UNINITIALIZED,
    val positionMs: Long = 0L,
    val durationMs: Long? = null,
    val error: YouTubeEmbedPlaybackError? = null
)

/** Maps the documented IFrame Player API state and error codes without a WebView dependency. */
object YouTubeEmbedPlaybackMapper {
    fun playerState(code: Int): YouTubeEmbedPlaybackStatus? = when (code) {
        -1, 5 -> YouTubeEmbedPlaybackStatus.READY // unstarted or cued
        0 -> YouTubeEmbedPlaybackStatus.ENDED
        1 -> YouTubeEmbedPlaybackStatus.PLAYING
        2 -> YouTubeEmbedPlaybackStatus.PAUSED
        3 -> YouTubeEmbedPlaybackStatus.BUFFERING
        else -> null
    }

    fun playerError(code: Int): YouTubeEmbedPlaybackError = when (code) {
        2 -> YouTubeEmbedPlaybackError(
            YouTubeEmbedPlaybackErrorKind.INVALID_VIDEO_ID,
            playerCode = code
        )
        100 -> YouTubeEmbedPlaybackError(
            YouTubeEmbedPlaybackErrorKind.VIDEO_UNAVAILABLE,
            playerCode = code
        )
        101, 150 -> YouTubeEmbedPlaybackError(
            YouTubeEmbedPlaybackErrorKind.EMBED_DISABLED,
            playerCode = code
        )
        153 -> YouTubeEmbedPlaybackError(
            YouTubeEmbedPlaybackErrorKind.CLIENT_IDENTIFICATION_MISSING,
            playerCode = code
        )
        else -> YouTubeEmbedPlaybackError(
            YouTubeEmbedPlaybackErrorKind.PLAYER_ERROR,
            playerCode = code
        )
    }

    fun programmaticPlaybackBlocked() = YouTubeEmbedPlaybackError(
        YouTubeEmbedPlaybackErrorKind.PROGRAMMATIC_PLAYBACK_BLOCKED
    )
}

/** Contract for a visible YouTube embed; it is independent of the ExoPlayer service/session. */
interface YouTubeEmbedPlaybackAdapter {
    val state: StateFlow<YouTubeEmbedPlaybackState>

    suspend fun initialize()

    /** Loads/cues a track without starting playback. Playback requires an explicit [play] call. */
    suspend fun loadTrack(track: YouTubeEmbedTrack, startPositionMs: Long = 0L)

    suspend fun play()

    suspend fun pause()

    suspend fun seekTo(positionMs: Long)

    /** Invalida comandos pendentes da faixa anterior ao selecionar uma nova faixa. */
    fun invalidatePendingCommands() {}

    fun release()
}
