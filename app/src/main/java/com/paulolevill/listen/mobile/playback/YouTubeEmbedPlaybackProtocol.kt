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

    /**
     * Valida a identidade do snapshot antes de processar seus eventos.
     * Durante a inicialização da página o HTML ainda não possui faixa ativa
     * (geração 0 e ids nulos); depois de carregar uma faixa, todos os campos
     * precisam pertencer à geração e à mídia atuais.
     */
    fun acceptsSnapshot(
        snapshotGeneration: Long,
        snapshotMediaId: String?,
        snapshotVideoId: String?
    ): Boolean {
        if (isReleased) return false
        val current = track
        if (current == null) {
            return !isReady &&
                snapshotGeneration == 0L &&
                snapshotMediaId == null &&
                snapshotVideoId == null
        }
        return isReady &&
            snapshotGeneration == generation &&
            snapshotMediaId == current.mediaId &&
            snapshotVideoId == current.videoId
    }

    fun canSendCommand(): Boolean = isReady && !isReleased

    fun release() {
        isReleased = true
        isReady = false
        track = null
        generation += 1L
    }
}

/**
 * Intenções de comando recebidas antes de o adaptador estar pronto.
 * Play/pause e seek são coalescidos pelo último valor, vinculados à geração e
 * à mídia da faixa quando ela começa e invalidados se a faixa mudar.
 */
internal data class YouTubeEmbedPendingCommand(
    val generation: Long? = null,
    val mediaId: String? = null,
    val videoId: String? = null,
    val playWhenReady: Boolean? = null,
    val seekPositionMs: Long? = null
) {
    val hasCommand: Boolean
        get() = playWhenReady != null || seekPositionMs != null
}

internal class YouTubeEmbedPendingCommands {
    private var command = YouTubeEmbedPendingCommand()

    fun setPlayWhenReady(
        value: Boolean,
        generation: Long? = null,
        mediaId: String? = null,
        videoId: String? = null
    ) {
        command = aligned(generation, mediaId, videoId).copy(playWhenReady = value)
    }

    fun setSeek(
        positionMs: Long,
        generation: Long? = null,
        mediaId: String? = null,
        videoId: String? = null
    ) {
        command = aligned(generation, mediaId, videoId).copy(seekPositionMs = positionMs)
    }

    fun bindTrack(generation: Long, mediaId: String, videoId: String): YouTubeEmbedPendingCommand {
        val current = command
        if (current.generation != null && !sameIdentity(current, generation, mediaId, videoId)) {
            command = YouTubeEmbedPendingCommand()
            return command
        }
        command = current.copy(
            generation = generation,
            mediaId = mediaId,
            videoId = videoId
        )
        return command
    }

    fun take(generation: Long, mediaId: String, videoId: String): YouTubeEmbedPendingCommand? {
        val current = command
        if (!current.hasCommand) return null
        if (current.generation != null && !sameIdentity(current, generation, mediaId, videoId)) {
            command = YouTubeEmbedPendingCommand()
            return null
        }
        command = YouTubeEmbedPendingCommand()
        return current.copy(
            generation = generation,
            mediaId = mediaId,
            videoId = videoId
        )
    }

    /** Invalida comandos já vinculados a uma faixa anterior, preservando os da inicialização corrente. */
    fun invalidateBound() {
        if (command.generation != null) command = YouTubeEmbedPendingCommand()
    }

    fun clear() {
        command = YouTubeEmbedPendingCommand()
    }

    private fun aligned(
        generation: Long?,
        mediaId: String?,
        videoId: String?
    ): YouTubeEmbedPendingCommand {
        val current = command
        if (!sameIdentity(current, generation, mediaId, videoId)) {
            return YouTubeEmbedPendingCommand(generation, mediaId, videoId)
        }
        return current
    }

    private fun sameIdentity(
        command: YouTubeEmbedPendingCommand,
        generation: Long?,
        mediaId: String?,
        videoId: String?
    ): Boolean = command.generation == generation &&
        command.mediaId == mediaId &&
        command.videoId == videoId
}

/** Indica se a sessão Media3 deve se apresentar como tocando com base no estado real do embed. */
internal fun isYouTubeSessionPlayWhenReady(
    playback: YouTubeEmbedPlaybackState?,
    playWhenReadyIntent: Boolean
): Boolean = when (playback?.status) {
    YouTubeEmbedPlaybackStatus.PLAYING,
    YouTubeEmbedPlaybackStatus.BUFFERING -> true

    YouTubeEmbedPlaybackStatus.INITIALIZING -> false

    YouTubeEmbedPlaybackStatus.LOADING ->
        playWhenReadyIntent && playback.track != null

    YouTubeEmbedPlaybackStatus.UNINITIALIZED,
    YouTubeEmbedPlaybackStatus.READY,
    YouTubeEmbedPlaybackStatus.PAUSED,
    YouTubeEmbedPlaybackStatus.ENDED,
    YouTubeEmbedPlaybackStatus.ERROR,
    YouTubeEmbedPlaybackStatus.UNAVAILABLE,
    YouTubeEmbedPlaybackStatus.EMBED_DISABLED,
    YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED,
    null -> false
}

/** Sincroniza a intenção da MediaSession quando o estado real do adaptador muda. */
internal fun syncYouTubePlayWhenReadyIntent(
    currentIntent: Boolean,
    state: YouTubeEmbedPlaybackState?
): Boolean = when (state?.status) {
    YouTubeEmbedPlaybackStatus.PLAYING,
    YouTubeEmbedPlaybackStatus.BUFFERING -> true

    YouTubeEmbedPlaybackStatus.INITIALIZING -> false

    YouTubeEmbedPlaybackStatus.LOADING -> currentIntent

    YouTubeEmbedPlaybackStatus.UNINITIALIZED,
    YouTubeEmbedPlaybackStatus.READY,
    YouTubeEmbedPlaybackStatus.PAUSED,
    YouTubeEmbedPlaybackStatus.ENDED,
    YouTubeEmbedPlaybackStatus.ERROR,
    YouTubeEmbedPlaybackStatus.UNAVAILABLE,
    YouTubeEmbedPlaybackStatus.EMBED_DISABLED,
    YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED,
    null -> false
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
