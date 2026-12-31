package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.recommendations.RecommendationExposureTracker
import com.paulolevill.listen.mobile.data.remote.HomeApi
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.dto.ALLOWED_RECOMMENDATION_EXPOSURE_SHELF_IDS
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val MINIMUM_LISTEN_SECONDS = 30

class PlaybackEventReporter(
    private val api: HomeApi = ApiClient.homeApi,
    private val scope: CoroutineScope,
    private val exposureTracker: RecommendationExposureTracker? = null
) {
    /**
     * Chaves de reproduções já reportadas nesta sessão de tela, evitando duplicações
     * causadas por callbacks repetidos de término, pause/resume ou troca de faixa.
     */
    private val reportedKeys = LinkedHashSet<String>()

    fun reportEnded(
        item: PlaybackQueueItem,
        positionMs: Long,
        completed: Boolean,
        sessionToken: Long = -1
    ) {
        reportPlayback(item, positionMs, completed, sessionToken)
    }

    private fun reportPlayback(
        item: PlaybackQueueItem,
        positionMs: Long,
        completed: Boolean,
        sessionToken: Long
    ) {
        val track = item.toCatalogTrack() ?: return
        val totalSeconds = (item.durationMs ?: 0L).let { (it / 1000L).toInt() }
        val listenedSeconds = (positionMs / 1000L).toInt().coerceIn(0, totalSeconds.coerceAtLeast(0))

        if (!isValidListening(listenedSeconds, totalSeconds, completed)) return

        val key = "${track.provider}:${track.externalId}:$sessionToken:$completed"
        if (!reportedKeys.add(key)) return

        scope.launch {
            try {
                api.recordListeningEvent(
                    com.paulolevill.listen.mobile.data.remote.dto.RecordListeningEventRequest(
                        track = track,
                        listenedSeconds = listenedSeconds,
                        totalSeconds = totalSeconds,
                        completed = completed,
                        skippedEarly = !completed && listenedSeconds in 1 until 30
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Reporting must never affect playback or block history recording.
            }

            try {
                api.recordListeningHistory(track)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Reporting must never affect playback.
            }

            val sourcePlaylistId = item.sourcePlaylistId?.trim()?.takeIf { it.isNotEmpty() }
            if (sourcePlaylistId != null) {
                try {
                    api.recordPlaylistPlay(sourcePlaylistId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Playlist play reporting must never affect playback.
                }
            }

            val sourceShelfId = item.sourceShelfId?.trim()?.lowercase()?.takeIf {
                it in ALLOWED_RECOMMENDATION_EXPOSURE_SHELF_IDS
            }
            if (sourceShelfId != null && exposureTracker != null) {
                try {
                    exposureTracker.recordPlayed(
                        shelfId = sourceShelfId,
                        provider = track.provider,
                        externalId = track.externalId
                    )
                    exposureTracker.persistBufferedEvents()
                    exposureTracker.flushPending()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Exposure reporting must never affect playback or other reporters.
                }
            }
        }
    }

    private fun isValidListening(listenedSeconds: Int, totalSeconds: Int, completed: Boolean): Boolean {
        if (completed) return true
        if (totalSeconds > 0 && listenedSeconds >= (totalSeconds / 2).coerceAtLeast(1)) return true
        return listenedSeconds >= MINIMUM_LISTEN_SECONDS
    }

    fun clearReportedKeys() {
        reportedKeys.clear()
    }
}

private fun PlaybackQueueItem.toCatalogTrack(): YouTubeCatalogTrack? {
    return when (this) {
        is PlaybackQueueItem.Media3 -> {
            val parts = media.mediaId.split(":", limit = 2)
            if (parts.size != 2) null else YouTubeCatalogTrack(
                provider = parts[0],
                externalId = parts[1],
                title = media.title.orEmpty(),
                artist = media.artist.orEmpty(),
                album = media.album.orEmpty(),
                durationSeconds = ((media.durationMs ?: 0L) / 1000L).toInt(),
                artworkUrl = media.artworkUri.orEmpty(),
                streamUrl = ""
            )
        }

        is PlaybackQueueItem.YouTube -> YouTubeCatalogTrack(
            provider = track.provider,
            externalId = track.externalId,
            title = track.title.orEmpty(),
            artist = track.artist.orEmpty(),
            album = track.album.orEmpty(),
            durationSeconds = ((track.durationMs ?: 0L) / 1000L).toInt(),
            artworkUrl = track.artworkUrl.orEmpty(),
            streamUrl = ""
        )
    }
}
