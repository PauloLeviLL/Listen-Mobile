package com.paulolevill.listen.mobile.ui.player

import com.paulolevill.listen.mobile.data.lyrics.LyricsCoordinator
import com.paulolevill.listen.mobile.data.lyrics.LyricsUiState
import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ListenApi
import com.paulolevill.listen.mobile.data.remote.TrackLyricsRepository
import com.paulolevill.listen.mobile.data.remote.dto.LyricLineDto
import com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse
import com.paulolevill.listen.mobile.playback.PlaybackMediaItem
import com.paulolevill.listen.mobile.playback.PlaybackModality
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerLyricsIntegrationTest {

    private data class Call(
        val title: String,
        val artist: String,
        val durationSeconds: Int?
    )

    private class FakeLyricsApi(
        private val base: ListenApi = ApiClient.createApi("http://127.0.0.1:1/"),
        private val handler: suspend (Call) -> TrackLyricsResponse
    ) : ListenApi by base {
        val calls = mutableListOf<Call>()

        override suspend fun getLyrics(
            title: String,
            artist: String,
            durationSeconds: Int?
        ): TrackLyricsResponse {
            val call = Call(title, artist, durationSeconds)
            calls += call
            return handler(call)
        }
    }

    private fun youtubeItem(
        externalId: String,
        itemId: String = "youtube:$externalId",
        title: String = "Song $externalId",
        artist: String = "Artist",
        durationMs: Long? = null
    ) = PlaybackQueueItem.YouTube(
        track = YouTubeEmbedTrack(
            videoId = "dQw4w9WgXcQ",
            provider = "youtube",
            externalId = externalId,
            title = title,
            artist = artist,
            album = null,
            artworkUrl = null,
            durationMs = durationMs
        ),
        itemId = itemId
    )

    private fun licensedStreamItem(
        mediaId: String = "stream-1",
        itemId: String = "occurrence-stream-1",
        title: String = "Licensed",
        artist: String = "Artist",
        durationMs: Long? = 200_000L
    ) = PlaybackQueueItem.Media3(
        media = PlaybackMediaItem(
            mediaId = mediaId,
            modality = PlaybackModality.LICENSED_STREAM,
            sourceUri = "https://example.test/audio.mp3",
            title = title,
            artist = artist,
            durationMs = durationMs
        ),
        itemId = itemId
    )

    private fun localItem() = PlaybackQueueItem.Media3(
        media = PlaybackMediaItem(
            mediaId = "local-1",
            modality = PlaybackModality.LOCAL,
            sourceUri = "android.resource://com.paulolevill.listen.mobile/raw/sample_audio",
            title = "Local",
            artist = "Artist",
            durationMs = 100_000L
        )
    )

    @Test
    fun lyricsRequestUsesMediaIdAndMapsEligibleModalities() {
        val youTubeItem = youtubeItem(
            externalId = "ext-1",
            itemId = "occ-yt",
            title = "Song",
            artist = "Artist",
            durationMs = null
        )
        val youTubeRequest = lyricsRequestFor(
            item = youTubeItem,
            sessionDurationMs = 185_500L
        )

        assertNotNull(youTubeRequest)
        youTubeRequest ?: return
        assertEquals(youTubeItem.mediaId, youTubeRequest.mediaId)
        assertNotEquals(youTubeItem.itemId, youTubeRequest.mediaId)
        assertEquals(PlaybackModality.YOUTUBE_EMBED, youTubeRequest.modality)
        assertEquals("Song", youTubeRequest.title)
        assertEquals("Artist", youTubeRequest.artist)
        assertEquals(185_500L, youTubeRequest.durationMs)

        val streamItem = licensedStreamItem()
        val streamRequest = lyricsRequestFor(
            item = streamItem,
            sessionDurationMs = 999_000L
        )

        assertNotNull(streamRequest)
        streamRequest ?: return
        assertEquals("stream-1", streamRequest.mediaId)
        assertNotEquals(streamItem.itemId, streamRequest.mediaId)
        assertEquals(PlaybackModality.LICENSED_STREAM, streamRequest.modality)
        assertEquals("Licensed", streamRequest.title)
        assertEquals("Artist", streamRequest.artist)
        assertEquals(200_000L, streamRequest.durationMs)
    }

    @Test
    fun lyricsRequestIsNotBuiltForLocalOrUnavailableModalities() {
        assertTrue(isLyricsEligible(PlaybackModality.YOUTUBE_EMBED))
        assertTrue(isLyricsEligible(PlaybackModality.LICENSED_STREAM))
        assertFalse(isLyricsEligible(PlaybackModality.LOCAL))
        assertFalse(isLyricsEligible(PlaybackModality.UNAVAILABLE))

        assertNull(lyricsRequestFor(localItem(), sessionDurationMs = 100_000L))
    }

    @Test
    fun lyricSeekPositionAcceptsOnlyValidTimestamps() {
        assertEquals(12_340L, lyricSeekPositionMs(12.34))
        assertEquals(0L, lyricSeekPositionMs(0.0))
        assertNull(lyricSeekPositionMs(null))
        assertNull(lyricSeekPositionMs(-0.1))
        assertNull(lyricSeekPositionMs(Double.NaN))
        assertNull(lyricSeekPositionMs(Double.POSITIVE_INFINITY))
        assertNull(lyricSeekPositionMs(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun sameTrackSyncWithLateDurationKeepsLyricsForMinimizeAndReopen() = runTest {
        val api = FakeLyricsApi { call ->
            TrackLyricsResponse(
                found = true,
                synced = true,
                lines = listOf(LyricLineDto(timeSeconds = 1.0, text = call.title))
            )
        }
        val coordinator = LyricsCoordinator(
            repository = TrackLyricsRepository(api),
            scope = backgroundScope
        )
        val track = youtubeItem(
            externalId = "a",
            title = "Track A",
            durationMs = null
        )

        coordinator.syncWithQueueItem(track, sessionDurationMs = null)
        runCurrent()

        assertEquals(listOf(Call("Track A", "Artist", null)), api.calls)
        val loaded = coordinator.state.value as LyricsUiState.Loaded
        assertEquals(listOf("Track A"), loaded.lines.map { it.text })

        // Simula a duração tardia e uma nova sincronização da mesma faixa ao
        // minimizar/reabrir o Full Player enquanto ela continua tocando.
        coordinator.syncWithQueueItem(track, sessionDurationMs = 180_000L)
        runCurrent()

        assertEquals(1, api.calls.size)
        val stillLoaded = coordinator.state.value as LyricsUiState.Loaded
        assertEquals(listOf("Track A"), stillLoaded.lines.map { it.text })
    }

    @Test
    fun syncWithQueueRequestsNewTrackUpdatesLyricsAndClearsWhenIneligible() = runTest {
        val api = FakeLyricsApi { call ->
            TrackLyricsResponse(
                found = true,
                synced = true,
                lines = listOf(LyricLineDto(timeSeconds = 1.0, text = call.title))
            )
        }
        val coordinator = LyricsCoordinator(
            repository = TrackLyricsRepository(api),
            scope = backgroundScope
        )
        val trackA = youtubeItem(
            externalId = "a",
            title = "Track A",
            durationMs = null
        )
        val trackB = youtubeItem(
            externalId = "b",
            title = "Track B",
            durationMs = 210_000L
        )

        coordinator.syncWithQueueItem(trackA, sessionDurationMs = null)
        runCurrent()
        assertEquals(1, api.calls.size)

        coordinator.syncWithQueueItem(trackB, sessionDurationMs = 210_000L)
        runCurrent()

        assertEquals(2, api.calls.size)
        assertEquals(Call("Track B", "Artist", 210), api.calls[1])
        val loadedB = coordinator.state.value as LyricsUiState.Loaded
        assertEquals(listOf("Track B"), loadedB.lines.map { it.text })

        coordinator.syncWithQueueItem(localItem(), sessionDurationMs = 100_000L)
        runCurrent()

        assertEquals(LyricsUiState.Idle, coordinator.state.value)
        assertEquals(2, api.calls.size)

        coordinator.syncWithQueueItem(trackB, sessionDurationMs = 210_000L)
        runCurrent()
        assertEquals(3, api.calls.size)

        coordinator.syncWithQueueItem(null, sessionDurationMs = null)
        runCurrent()

        assertEquals(LyricsUiState.Idle, coordinator.state.value)
        assertEquals(3, api.calls.size)
    }

    @Test
    fun oldTrackResponseDoesNotOverwriteLyricsOfNewTrack() = runTest {
        val gateA = CompletableDeferred<TrackLyricsResponse>()
        val gateB = CompletableDeferred<TrackLyricsResponse>()
        val api = FakeLyricsApi { call ->
            if (call.title == "Track A") gateA.await() else gateB.await()
        }
        val coordinator = LyricsCoordinator(
            repository = TrackLyricsRepository(api),
            scope = backgroundScope
        )
        val trackA = youtubeItem(externalId = "a", title = "Track A")
        val trackB = youtubeItem(externalId = "b", title = "Track B")

        coordinator.syncWithQueueItem(trackA, sessionDurationMs = null)
        runCurrent()
        coordinator.syncWithQueueItem(trackB, sessionDurationMs = null)
        runCurrent()
        assertEquals(2, api.calls.size)

        gateB.complete(
            TrackLyricsResponse(
                found = true,
                synced = true,
                lines = listOf(LyricLineDto(timeSeconds = 2.0, text = "Track B"))
            )
        )
        runCurrent()
        assertEquals(
            listOf("Track B"),
            (coordinator.state.value as LyricsUiState.Loaded).lines.map { it.text }
        )

        gateA.complete(
            TrackLyricsResponse(
                found = true,
                synced = true,
                lines = listOf(LyricLineDto(timeSeconds = 1.0, text = "Track A"))
            )
        )
        runCurrent()
        assertEquals(
            listOf("Track B"),
            (coordinator.state.value as LyricsUiState.Loaded).lines.map { it.text }
        )
    }
}
