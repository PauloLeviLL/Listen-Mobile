package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolveRequest
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.Locale

sealed interface CatalogPlaybackResult {
    data class Started(val mediaId: String) : CatalogPlaybackResult
    data class EmbedOnly(val track: YouTubeEmbedTrack) : CatalogPlaybackResult {
        val videoId: String get() = track.videoId
        val mediaId: String get() = track.mediaId
    }
    data class Unavailable(val reason: String) : CatalogPlaybackResult
    data class Failed(
        val kind: FailureKind,
        val httpCode: Int? = null
    ) : CatalogPlaybackResult
    data object Superseded : CatalogPlaybackResult

    enum class FailureKind {
        INVALID_TRACK,
        HTTP,
        NETWORK,
        TIMEOUT,
        INVALID_RESPONSE,
        SESSION_UNAVAILABLE
    }
}

/** Resolve catalog selections and forward only valid ExoPlayer sources to a caller-provided queue action. */
class CatalogPlaybackCoordinator(
    private val resolve: suspend (PlaybackResolveRequest) -> ApiResult<PlaybackResolutionResponse>,
    private val now: () -> Instant = Instant::now
) {
    private val selectionLock = Any()
    private var latestSelection = 0L

    suspend fun select(
        track: YouTubeCatalogTrack,
        enqueueAndPlay: (PlaybackMediaItem) -> Boolean
    ): CatalogPlaybackResult {
        val selectionId = synchronized(selectionLock) { ++latestSelection }
        val provider = track.provider.trim()
        val externalId = track.externalId.trim()
        if (provider.isEmpty() || externalId.isEmpty()) {
            return CatalogPlaybackResult.Failed(CatalogPlaybackResult.FailureKind.INVALID_TRACK)
        }

        val response = resolve(
            PlaybackResolveRequest(
                provider = provider,
                externalId = externalId,
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationSeconds = track.durationSeconds.takeIf { it > 0 }?.toDouble()
                // streamUrl is intentionally omitted: catalog URLs are not playback authorization.
            )
        )
        currentCoroutineContext().ensureActive()

        if (!isLatest(selectionId)) return CatalogPlaybackResult.Superseded

        val resolution = when (response) {
            is ApiResult.Success -> mapResponse(track, response.data)
            is ApiResult.HttpError -> return CatalogPlaybackResult.Failed(
                CatalogPlaybackResult.FailureKind.HTTP,
                response.code
            )
            is ApiResult.NetworkError -> return CatalogPlaybackResult.Failed(
                CatalogPlaybackResult.FailureKind.NETWORK
            )
            is ApiResult.Timeout -> return CatalogPlaybackResult.Failed(
                CatalogPlaybackResult.FailureKind.TIMEOUT
            )
            is ApiResult.InvalidResponse -> return CatalogPlaybackResult.Failed(
                CatalogPlaybackResult.FailureKind.INVALID_RESPONSE
            )
        }

        return synchronized(selectionLock) {
            if (selectionId != latestSelection) return@synchronized CatalogPlaybackResult.Superseded

            when (resolution) {
                is Resolution.Playable -> {
                    val accepted = try {
                        enqueueAndPlay(resolution.item)
                    } catch (_: IllegalStateException) {
                        false
                    }
                    if (accepted) {
                        CatalogPlaybackResult.Started(resolution.item.mediaId)
                    } else {
                        CatalogPlaybackResult.Failed(
                            CatalogPlaybackResult.FailureKind.SESSION_UNAVAILABLE
                        )
                    }
                }
                is Resolution.EmbedOnly -> CatalogPlaybackResult.EmbedOnly(resolution.track)
                is Resolution.Unavailable -> CatalogPlaybackResult.Unavailable(resolution.reason)
                Resolution.Invalid -> CatalogPlaybackResult.Failed(
                    CatalogPlaybackResult.FailureKind.INVALID_RESPONSE
                )
            }
        }
    }

    private fun isLatest(selectionId: Long): Boolean = synchronized(selectionLock) {
        selectionId == latestSelection
    }

    private fun mapResponse(
        track: YouTubeCatalogTrack,
        response: PlaybackResolutionResponse
    ): Resolution {
        if (!response.provider.trim().equals(track.provider.trim(), ignoreCase = true) ||
            response.externalId.trim() != track.externalId.trim()
        ) {
            return Resolution.Invalid
        }

        return when (response.modality.trim().uppercase(Locale.ROOT)) {
            "LOCAL" -> {
                if (!response.available) return Resolution.Invalid
                buildMediaItem(track, PlaybackModality.LOCAL, response.streamUrl)
            }
            "LICENSED STREAM" -> {
                if (!response.available || isExpired(response.expiresAtUtc)) return Resolution.Invalid
                buildMediaItem(track, PlaybackModality.LICENSED_STREAM, response.streamUrl)
            }
            "YOUTUBE EMBED" -> {
                if (!response.available) return Resolution.Invalid
                val videoId = response.embedVideoId?.trim()?.takeIf(String::isNotEmpty)
                    ?: return Resolution.Invalid
                Resolution.EmbedOnly(track.toYouTubeEmbedTrack(videoId))
            }
            "UNAVAILABLE" -> {
                if (response.available) return Resolution.Invalid
                Resolution.Unavailable(
                    response.reason?.takeIf(String::isNotBlank)
                        ?: "Nenhuma fonte reproduzível está disponível para esta faixa."
                )
            }
            else -> Resolution.Invalid
        }
    }

    private fun buildMediaItem(
        track: YouTubeCatalogTrack,
        modality: PlaybackModality,
        sourceUri: String?
    ): Resolution {
        val item = PlaybackMediaItem(
            mediaId = "${track.provider.trim().lowercase(Locale.ROOT)}:${track.externalId.trim()}",
            modality = modality,
            sourceUri = sourceUri,
            title = track.title,
            artist = track.artist,
            album = track.album,
            artworkUri = track.artworkUrl.takeIf(String::isNotBlank),
            durationMs = track.durationSeconds.takeIf { it > 0 }?.toLong()?.times(1_000L)
        )

        return try {
            item.validateSourceUri()
            Resolution.Playable(item)
        } catch (_: IllegalArgumentException) {
            Resolution.Invalid
        }
    }

    private fun YouTubeCatalogTrack.toYouTubeEmbedTrack(videoId: String) = YouTubeEmbedTrack(
        videoId = videoId,
        provider = provider.trim(),
        externalId = externalId.trim(),
        title = title.takeIf(String::isNotBlank),
        artist = artist.takeIf(String::isNotBlank),
        album = album.takeIf(String::isNotBlank),
        artworkUrl = artworkUrl.takeIf(String::isNotBlank),
        durationMs = durationSeconds.takeIf { it > 0 }?.toLong()?.times(1_000L)
    )

    private fun isExpired(expiresAtUtc: String?): Boolean {
        if (expiresAtUtc.isNullOrBlank()) return false
        val expiresAt = try {
            OffsetDateTime.parse(expiresAtUtc).toInstant()
        } catch (_: DateTimeParseException) {
            return true
        }
        return !expiresAt.isAfter(now())
    }

    private sealed interface Resolution {
        data class Playable(val item: PlaybackMediaItem) : Resolution
        data class EmbedOnly(val track: YouTubeEmbedTrack) : Resolution
        data class Unavailable(val reason: String) : Resolution
        data object Invalid : Resolution
    }
}
