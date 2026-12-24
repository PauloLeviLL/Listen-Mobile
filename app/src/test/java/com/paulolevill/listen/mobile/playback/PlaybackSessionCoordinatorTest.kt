package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackSessionCoordinatorTest {

    @Test
    fun embedOnlyForwardsToYouTubeAdapterOpensFullPlayerAndNeverTouchesMedia3Queue() = runTest {
        val fakeAdapter = FakeYouTubeEmbedPlaybackAdapter()
        var media3Enqueued = 0
        var media3Stopped = 0
        val session = PlaybackSessionCoordinator(
            catalogCoordinator = CatalogPlaybackCoordinator(
                resolve = {
                    success(
                        modality = "YOUTUBE EMBED",
                        externalId = it.externalId,
                        embedVideoId = "dQw4w9WgXcQ"
                    )
                }
            ),
            scope = this,
            createYouTubeAdapter = { fakeAdapter },
            enqueueAndPlayMedia3 = {
                media3Enqueued++
                true
            },
            stopMedia3 = { media3Stopped++ }
        )

        session.selectCatalogTrack(catalogTrack("track-embed"))
        advanceUntilIdle()

        assertEquals(0, media3Enqueued)
        assertEquals(1, media3Stopped)
        assertEquals(ActivePlaybackModality.YOUTUBE_EMBED, session.uiState.value.modality)
        assertTrue(session.uiState.value.fullPlayerVisible)
        assertEquals("youtube:track-embed", session.uiState.value.activeYouTubeTrack?.mediaId)
        assertEquals("dQw4w9WgXcQ", fakeAdapter.loadedTracks.single().videoId)
        assertFalse(fakeAdapter.released)
    }

    @Test
    fun transitionFromMedia3ToYouTubeStopsMedia3AndStartsYouTube() = runTest {
        val fakeAdapter = FakeYouTubeEmbedPlaybackAdapter()
        val media3Queue = mutableListOf<String>()
        var media3Stopped = 0
        val session = PlaybackSessionCoordinator(
            catalogCoordinator = CatalogPlaybackCoordinator(
                resolve = { req ->
                    if (req.externalId == "local-1") {
                        success(
                            modality = "LOCAL",
                            externalId = "local-1",
                            streamUrl = "android.resource://com.paulolevill.listen.mobile/1"
                        )
                    } else {
                        success(
                            modality = "YOUTUBE EMBED",
                            externalId = req.externalId,
                            embedVideoId = "M7lc1UVf-VE"
                        )
                    }
                }
            ),
            scope = this,
            createYouTubeAdapter = { fakeAdapter },
            enqueueAndPlayMedia3 = {
                media3Queue.clear()
                media3Queue += it.mediaId
                true
            },
            stopMedia3 = {
                media3Stopped++
                media3Queue.clear()
            }
        )

        session.selectCatalogTrack(catalogTrack("local-1"))
        advanceUntilIdle()
        assertEquals(ActivePlaybackModality.MEDIA3, session.uiState.value.modality)
        assertEquals(listOf("youtube:local-1"), media3Queue)

        session.selectCatalogTrack(catalogTrack("yt-2"))
        advanceUntilIdle()

        assertEquals(1, media3Stopped)
        assertTrue(media3Queue.isEmpty())
        assertEquals(ActivePlaybackModality.YOUTUBE_EMBED, session.uiState.value.modality)
        assertTrue(session.uiState.value.fullPlayerVisible)
        assertEquals("M7lc1UVf-VE", fakeAdapter.loadedTracks.single().videoId)
    }

    @Test
    fun transitionFromYouTubeToMedia3ReleasesYouTubeAdapterAndStartsMedia3() = runTest {
        val fakeAdapter = FakeYouTubeEmbedPlaybackAdapter()
        val media3Queue = mutableListOf<String>()
        val session = PlaybackSessionCoordinator(
            catalogCoordinator = CatalogPlaybackCoordinator(
                resolve = { req ->
                    if (req.externalId == "yt-1") {
                        success(
                            modality = "YOUTUBE EMBED",
                            externalId = "yt-1",
                            embedVideoId = "dQw4w9WgXcQ"
                        )
                    } else {
                        success(
                            modality = "LICENSED STREAM",
                            externalId = req.externalId,
                            streamUrl = "https://audio.example/licensed.m4a"
                        )
                    }
                }
            ),
            scope = this,
            createYouTubeAdapter = { fakeAdapter },
            enqueueAndPlayMedia3 = {
                media3Queue.clear()
                media3Queue += it.mediaId
                true
            },
            stopMedia3 = { media3Queue.clear() }
        )

        session.selectCatalogTrack(catalogTrack("yt-1"))
        advanceUntilIdle()
        assertEquals(ActivePlaybackModality.YOUTUBE_EMBED, session.uiState.value.modality)
        assertFalse(fakeAdapter.released)

        session.selectCatalogTrack(catalogTrack("stream-2"))
        advanceUntilIdle()

        assertTrue(fakeAdapter.released)
        assertNull(session.youTubeAdapter.value)
        assertNull(session.uiState.value.activeYouTubeTrack)
        assertEquals(ActivePlaybackModality.MEDIA3, session.uiState.value.modality)
        assertEquals(listOf("youtube:stream-2"), media3Queue)
    }

    @Test
    fun lateResolutionFromPreviousSelectionIsIgnored() = runTest {
        val oldResponse = CompletableDeferred<ApiResult<PlaybackResolutionResponse>>()
        val fakeAdapter = FakeYouTubeEmbedPlaybackAdapter()
        val session = PlaybackSessionCoordinator(
            catalogCoordinator = CatalogPlaybackCoordinator(
                resolve = { req ->
                    if (req.externalId == "old-yt") {
                        oldResponse.await()
                    } else {
                        success(
                            modality = "YOUTUBE EMBED",
                            externalId = req.externalId,
                            embedVideoId = "M7lc1UVf-VE"
                        )
                    }
                }
            ),
            scope = this,
            createYouTubeAdapter = { fakeAdapter },
            enqueueAndPlayMedia3 = { true },
            stopMedia3 = {}
        )

        session.selectCatalogTrack(catalogTrack("old-yt"))
        session.selectCatalogTrack(catalogTrack("new-yt"))
        advanceUntilIdle()

        oldResponse.complete(
            success(
                modality = "YOUTUBE EMBED",
                externalId = "old-yt",
                embedVideoId = "dQw4w9WgXcQ"
            )
        )
        advanceUntilIdle()

        assertEquals(1, fakeAdapter.loadedTracks.size)
        assertEquals("youtube:new-yt", fakeAdapter.loadedTracks.single().mediaId)
        assertEquals("M7lc1UVf-VE", fakeAdapter.loadedTracks.single().videoId)
    }

    @Test
    fun endYouTubeSessionAndReleaseCleanUpAdapterAndState() = runTest {
        val fakeAdapter = FakeYouTubeEmbedPlaybackAdapter()
        val session = PlaybackSessionCoordinator(
            catalogCoordinator = CatalogPlaybackCoordinator(
                resolve = {
                    success(
                        modality = "YOUTUBE EMBED",
                        externalId = it.externalId,
                        embedVideoId = "dQw4w9WgXcQ"
                    )
                }
            ),
            scope = this,
            createYouTubeAdapter = { fakeAdapter },
            enqueueAndPlayMedia3 = { true },
            stopMedia3 = {}
        )

        session.selectCatalogTrack(catalogTrack("yt-1"))
        advanceUntilIdle()
        assertTrue(session.uiState.value.fullPlayerVisible)

        // Fechar o Full Player não libera a sessão YouTube
        session.closeFullPlayer()
        assertFalse(session.uiState.value.fullPlayerVisible)
        assertFalse(fakeAdapter.released)
        assertEquals("youtube:yt-1", session.uiState.value.activeYouTubeTrack?.mediaId)

        // Encerrar a sessão libera o adaptador e limpa o estado
        session.endYouTubeSession()
        assertTrue(fakeAdapter.released)
        assertNull(session.youTubeAdapter.value)
        assertNull(session.uiState.value.activeYouTubeTrack)
        assertEquals(ActivePlaybackModality.NONE, session.uiState.value.modality)
    }

    @Test
    fun unavailablePreservesExistingSessionState() = runTest {
        val media3Queue = mutableListOf<String>()
        var unavailableMessage: String? = null
        val session = PlaybackSessionCoordinator(
            catalogCoordinator = CatalogPlaybackCoordinator(
                resolve = { req ->
                    if (req.externalId == "ok") {
                        success(
                            modality = "LOCAL",
                            externalId = "ok",
                            streamUrl = "android.resource://com.paulolevill.listen.mobile/1"
                        )
                    } else {
                        success(
                            available = false,
                            modality = "UNAVAILABLE",
                            externalId = req.externalId,
                            reason = "Faixa indisponível na região."
                        )
                    }
                }
            ),
            scope = this,
            createYouTubeAdapter = { FakeYouTubeEmbedPlaybackAdapter() },
            enqueueAndPlayMedia3 = {
                media3Queue.clear()
                media3Queue += it.mediaId
                true
            },
            stopMedia3 = { media3Queue.clear() },
            onUnavailable = { unavailableMessage = it }
        )

        session.selectCatalogTrack(catalogTrack("ok"))
        advanceUntilIdle()
        session.selectCatalogTrack(catalogTrack("blocked"))
        advanceUntilIdle()

        assertEquals("Faixa indisponível na região.", unavailableMessage)
        assertEquals(ActivePlaybackModality.MEDIA3, session.uiState.value.modality)
        assertEquals(listOf("youtube:ok"), media3Queue)
    }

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

    private fun success(
        available: Boolean = true,
        modality: String,
        externalId: String = "track-1",
        streamUrl: String? = null,
        embedVideoId: String? = null,
        reason: String? = null
    ) = ApiResult.Success(
        PlaybackResolutionResponse(
            provider = "youtube",
            externalId = externalId,
            available = available,
            modality = modality,
            streamUrl = streamUrl,
            embedVideoId = embedVideoId,
            expiresAtUtc = null,
            reason = reason
        )
    )

    private class FakeYouTubeEmbedPlaybackAdapter : YouTubeEmbedPlaybackAdapter {
        private val mutableState = MutableStateFlow(YouTubeEmbedPlaybackState())
        override val state: StateFlow<YouTubeEmbedPlaybackState> = mutableState
        val loadedTracks = mutableListOf<YouTubeEmbedTrack>()
        var released = false

        override suspend fun initialize() = Unit

        override suspend fun loadTrack(track: YouTubeEmbedTrack, startPositionMs: Long) {
            loadedTracks += track
            mutableState.value = YouTubeEmbedPlaybackState(
                track = track,
                status = YouTubeEmbedPlaybackStatus.LOADING,
                durationMs = track.durationMs
            )
        }

        override suspend fun play() = Unit
        override suspend fun pause() = Unit
        override suspend fun seekTo(positionMs: Long) = Unit

        override fun release() {
            released = true
            mutableState.value = YouTubeEmbedPlaybackState()
        }
    }
}
