package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.remote.HomeApi
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class PlaybackEventReporter(
    private val api: HomeApi = ApiClient.homeApi,
    private val scope: CoroutineScope
) {
    fun reportEnded(item: PlaybackQueueItem, positionMs: Long, completed: Boolean) {
        val track = item.toCatalogTrack() ?: return
        val totalSeconds = (item.durationMs ?: 0L).let { (it / 1000L).toInt() }
        val listenedSeconds = (positionMs / 1000L).toInt().coerceIn(0, totalSeconds.coerceAtLeast(0))
        val skippedEarly = !completed && listenedSeconds in 1 until 30

        scope.launch {
            try {
                api.recordListeningEvent(
                    com.paulolevill.listen.mobile.data.remote.dto.RecordListeningEventRequest(
                        track = track,
                        listenedSeconds = listenedSeconds,
                        totalSeconds = totalSeconds,
                        completed = completed,
                        skippedEarly = skippedEarly
                    )
                )
                api.recordListeningHistory(track)
            } catch (_: Exception) {
                // Reporting must never affect playback.
            }
        }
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
