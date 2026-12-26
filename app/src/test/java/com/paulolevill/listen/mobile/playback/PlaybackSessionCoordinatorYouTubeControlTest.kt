package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackSessionCoordinatorYouTubeControlTest {

    @Test
    fun playDuringInitializationIsDispatchedOnceAfterLoading() = runTest {
        val adapter = ControlledAdapter().apply { loadGate = CompletableDeferred() }
        val session = session(this, adapter)

        session.selectCatalogTrack(catalogTrack("yt-1"))
        runCurrent()
        assertEquals(1, adapter.loadCalls)
        assertEquals(0, adapter.playCalls)

        session.play()
        runCurrent()
        assertEquals(1, adapter.playCalls)

        adapter.loadGate?.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, adapter.playCalls)
        assertEquals(0, adapter.pauseCalls)
    }

    @Test
    fun pauseDuringInitializationIsPreservedAndPreventsAutoPlay() = runTest {
        val adapter = ControlledAdapter().apply { loadGate = CompletableDeferred() }
        val session = session(this, adapter)

        session.selectCatalogTrack(catalogTrack("yt-1"))
        runCurrent()
        assertEquals(1, adapter.loadCalls)

        session.pause()
        runCurrent()
        assertEquals(1, adapter.pauseCalls)

        adapter.loadGate?.complete(Unit)
        advanceUntilIdle()

        assertEquals(0, adapter.playCalls)
        assertEquals(1, adapter.pauseCalls)
    }

    @Test
    fun seekDuringInitializationIsForwardedToAdapter() = runTest {
        val adapter = ControlledAdapter().apply { loadGate = CompletableDeferred() }
        val session = session(this, adapter)

        session.selectCatalogTrack(catalogTrack("yt-1"))
        runCurrent()

        assertTrue(session.seekTo(42_000L))
        runCurrent()
        assertEquals(listOf(42_000L), adapter.seekCalls)

        adapter.loadGate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(42_000L), adapter.seekCalls)
    }

    @Test
    fun rapidToggleDuringInitializationAlternatesAndDoesNotDuplicateAutoPlay() = runTest {
        val adapter = ControlledAdapter().apply { loadGate = CompletableDeferred() }
        val session = session(this, adapter)

        session.selectCatalogTrack(catalogTrack("yt-1"))
        runCurrent()

        session.togglePlayPause()
        runCurrent()
        assertEquals(1, adapter.playCalls)
        assertEquals(0, adapter.pauseCalls)

        session.togglePlayPause()
        runCurrent()
        assertEquals(1, adapter.playCalls)
        assertEquals(1, adapter.pauseCalls)

        session.togglePlayPause()
        runCurrent()
        assertEquals(2, adapter.playCalls)
        assertEquals(1, adapter.pauseCalls)

        adapter.loadGate?.complete(Unit)
        advanceUntilIdle()
        assertEquals(2, adapter.playCalls)
        assertEquals(1, adapter.pauseCalls)
    }

    @Test
    fun repeatedPauseCallsAreDeduplicatedUntilStateChanges() = runTest {
        val adapter = ControlledAdapter()
        val session = session(this, adapter)

        session.selectCatalogTrack(catalogTrack("yt-1"))
        advanceUntilIdle()
        assertEquals(1, adapter.playCalls)
        adapter.emit(YouTubeEmbedPlaybackStatus.PLAYING)
        advanceUntilIdle()

        session.pause()
        session.pause()
        runCurrent()
        assertEquals(1, adapter.pauseCalls)

        adapter.emit(YouTubeEmbedPlaybackStatus.PAUSED)
        advanceUntilIdle()
        session.pause()
        runCurrent()
        assertEquals(1, adapter.pauseCalls)

        session.togglePlayPause()
        advanceUntilIdle()
        assertEquals(2, adapter.playCalls)
    }

    @Test
    fun pausedEndedAndErrorStatesSyncToggleAndAllowRetryPlay() = runTest {
        val adapter = ControlledAdapter()
        val session = session(this, adapter)

        session.selectCatalogTrack(catalogTrack("yt-1"))
        advanceUntilIdle()
        adapter.emit(YouTubeEmbedPlaybackStatus.PLAYING)
        advanceUntilIdle()

        adapter.emit(YouTubeEmbedPlaybackStatus.PAUSED)
        advanceUntilIdle()
        assertEquals(PlaybackStatus.PAUSED, session.uiState.value.playbackStatus)
        assertFalse(session.uiState.value.isPlaying)
        session.togglePlayPause()
        advanceUntilIdle()
        assertEquals(2, adapter.playCalls)

        adapter.emit(YouTubeEmbedPlaybackStatus.ENDED)
        advanceUntilIdle()
        assertEquals(PlaybackStatus.ENDED, session.uiState.value.playbackStatus)
        session.play()
        advanceUntilIdle()
        assertEquals(3, adapter.playCalls)

        adapter.emit(
            YouTubeEmbedPlaybackStatus.ERROR,
            error = YouTubeEmbedPlaybackError(YouTubeEmbedPlaybackErrorKind.PLAYER_ERROR)
        )
        advanceUntilIdle()
        assertEquals(PlaybackStatus.ERROR, session.uiState.value.playbackStatus)
        session.togglePlayPause()
        advanceUntilIdle()
        assertEquals(4, adapter.playCalls)
    }

    @Test
    fun youtubeToYoutubeInvalidatesPreviousPendingCommandsAndReusesAdapter() = runTest {
        val adapter = ControlledAdapter().apply { loadGate = CompletableDeferred() }
        val session = session(this, adapter)

        session.selectCatalogTrack(catalogTrack("yt-1"))
        runCurrent()
        session.pause()
        runCurrent()
        assertEquals(1, adapter.pauseCalls)

        adapter.loadGate = null
        session.selectCatalogTrack(catalogTrack("yt-2"))
        advanceUntilIdle()

        assertEquals(2, adapter.loadCalls)
        assertTrue(adapter.invalidateCalls >= 1)
        assertEquals("youtube:yt-2", session.uiState.value.activeYouTubeTrack?.mediaId)
        assertEquals(1, adapter.playCalls)
    }

    @Test
    fun youtubeToMedia3StopsForwardingCommandsToReleasedAdapter() = runTest {
        val adapter = ControlledAdapter()
        val resolvedMedia = mutableListOf<String>()
        val session = PlaybackSessionCoordinator(
            catalogCoordinator = CatalogPlaybackCoordinator(
                resolve = { req ->
                    if (req.externalId == "local-1") {
                        ApiResult.Success(
                            PlaybackResolutionResponse(
                                provider = "youtube",
                                externalId = "local-1",
                                available = true,
                                modality = "LOCAL",
                                streamUrl = "android.resource://com.paulolevill.listen.mobile/1"
                            )
                        )
                    } else {
                        embedSuccess(req.externalId)
                    }
                }
            ),
            scope = this,
            createYouTubeAdapter = { adapter },
            enqueueAndPlayMedia3 = {
                resolvedMedia += it.mediaId
                true
            },
            stopMedia3 = {}
        )

        session.selectCatalogTrack(catalogTrack("yt-1"))
        advanceUntilIdle()
        val playsBefore = adapter.playCalls
        val pausesBefore = adapter.pauseCalls

        session.selectCatalogTrack(catalogTrack("local-1"))
        advanceUntilIdle()

        assertTrue(adapter.released)
        assertEquals(ActivePlaybackModality.MEDIA3, session.uiState.value.modality)
        assertEquals(listOf("youtube:local-1"), resolvedMedia)
        assertNull(session.youTubeAdapter.value)

        session.togglePlayPause()
        session.play()
        session.pause()
        advanceUntilIdle()
        assertEquals(playsBefore, adapter.playCalls)
        assertEquals(pausesBefore, adapter.pauseCalls)
    }

    private fun session(
        scope: kotlinx.coroutines.CoroutineScope,
        adapter: ControlledAdapter
    ) = PlaybackSessionCoordinator(
        catalogCoordinator = CatalogPlaybackCoordinator(
            resolve = { req -> embedSuccess(req.externalId) }
        ),
        scope = scope,
        createYouTubeAdapter = { adapter },
        enqueueAndPlayMedia3 = { true },
        stopMedia3 = {}
    )

    private fun embedSuccess(externalId: String) = ApiResult.Success(
        PlaybackResolutionResponse(
            provider = "youtube",
            externalId = externalId,
            available = true,
            modality = "YOUTUBE EMBED",
            embedVideoId = "dQw4w9WgXcQ"
        )
    )

    private fun catalogTrack(externalId: String) = YouTubeCatalogTrack(
        provider = "youtube",
        externalId = externalId,
        title = "Título $externalId",
        artist = "Artista",
        album = "Álbum",
        durationSeconds = 180,
        artworkUrl = "https://image.example/cover.jpg",
        streamUrl = "https://legacy.example/ignored"
    )

    private class ControlledAdapter : YouTubeEmbedPlaybackAdapter {
        private val mutableState = MutableStateFlow(YouTubeEmbedPlaybackState())
        override val state: StateFlow<YouTubeEmbedPlaybackState> = mutableState
        var loadGate: CompletableDeferred<Unit>? = null
        var loadCalls = 0
        var playCalls = 0
        var pauseCalls = 0
        var invalidateCalls = 0
        var released = false
        val loadedTracks = mutableListOf<YouTubeEmbedTrack>()
        val seekCalls = mutableListOf<Long>()
        private var lastTrack: YouTubeEmbedTrack? = null

        override suspend fun initialize() = Unit

        override suspend fun loadTrack(track: YouTubeEmbedTrack, startPositionMs: Long) {
            loadCalls++
            loadedTracks += track
            lastTrack = track
            mutableState.value = YouTubeEmbedPlaybackState(
                track = track,
                status = YouTubeEmbedPlaybackStatus.LOADING,
                durationMs = track.durationMs
            )
            loadGate?.await()
        }

        override suspend fun play() {
            playCalls++
        }

        override suspend fun pause() {
            pauseCalls++
        }

        override suspend fun seekTo(positionMs: Long) {
            seekCalls += positionMs
        }

        override fun invalidatePendingCommands() {
            invalidateCalls++
        }

        override fun release() {
            released = true
            mutableState.value = YouTubeEmbedPlaybackState()
        }

        fun emit(
            status: YouTubeEmbedPlaybackStatus,
            error: YouTubeEmbedPlaybackError? = null
        ) {
            val track = lastTrack
            mutableState.value = YouTubeEmbedPlaybackState(
                track = track,
                status = status,
                durationMs = track?.durationMs,
                error = error
            )
        }
    }
}
