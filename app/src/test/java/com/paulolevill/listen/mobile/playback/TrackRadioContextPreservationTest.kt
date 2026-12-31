package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.TrackRecommendationsSource
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse
import com.paulolevill.listen.mobile.data.remote.dto.TrackRadioResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TrackRadioContextPreservationTest {

    private fun track(id: String, title: String = "Song $id") = YouTubeCatalogTrack(
        provider = "youtube",
        externalId = id,
        title = title,
        artist = "Artist $id",
        album = "Album",
        durationSeconds = 180,
        artworkUrl = "",
        streamUrl = ""
    )

    private class Harness(scope: CoroutineScope) {
        val radioCalls = mutableListOf<String>()
        var recommendations: List<YouTubeCatalogTrack> = emptyList()
        val modalities = mutableMapOf<String, String>()

        private val catalog = CatalogPlaybackCoordinator(
            resolve = { req ->
                val modality = modalities[req.externalId] ?: "YOUTUBE EMBED"
                ApiResult.Success(
                    if (modality == "LICENSED STREAM") {
                        PlaybackResolutionResponse(
                            provider = req.provider,
                            externalId = req.externalId,
                            available = true,
                            modality = "LICENSED STREAM",
                            streamUrl = "https://cdn.example.com/${req.externalId}.m4a"
                        )
                    } else {
                        PlaybackResolutionResponse(
                            provider = req.provider,
                            externalId = req.externalId,
                            available = true,
                            modality = "YOUTUBE EMBED",
                            embedVideoId = req.externalId
                        )
                    }
                )
            }
        )

        private val source = object : TrackRecommendationsSource {
            override suspend fun getTrackRecommendations(
                provider: String,
                externalId: String,
                limit: Int,
                exclude: List<String>,
                sessionId: String?
            ): ApiResult<TrackRadioResponse> {
                radioCalls.add(externalId)
                return ApiResult.Success(
                    TrackRadioResponse(
                        seed = YouTubeCatalogTrack(
                            provider = provider,
                            externalId = externalId,
                            title = "Seed",
                            artist = "Artist",
                            album = "Album",
                            durationSeconds = 180,
                            artworkUrl = "",
                            streamUrl = ""
                        ),
                        recommendations = recommendations,
                        count = recommendations.size,
                        hasMore = false,
                        source = "listenbrainz-lb-radio",
                        reason = "",
                        sessionId = sessionId ?: "11111111-1111-4111-8111-111111111111",
                        hasCandidatesToProcess = false,
                        temporarilyUnavailable = false
                    )
                )
            }
        }

        val coordinator = PlaybackSessionCoordinator(
            catalogCoordinator = catalog,
            scope = scope,
            createYouTubeAdapter = { FakeYouTubeAdapter() },
            enqueueAndPlayMedia3 = { true },
            stopMedia3 = {},
            recommendationsSource = source
        )
    }

    private class FakeYouTubeAdapter : YouTubeEmbedPlaybackAdapter {
        private val mutableState = MutableStateFlow(YouTubeEmbedPlaybackState())
        override val state: StateFlow<YouTubeEmbedPlaybackState> = mutableState

        override suspend fun initialize() = Unit
        override suspend fun loadTrack(track: YouTubeEmbedTrack, startPositionMs: Long) {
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
            mutableState.value = YouTubeEmbedPlaybackState()
        }
    }

    @Test
    fun selectTrackWithRadioPreservesTrackRadioInUiStateForYouTubeAndMedia3() = runTest {
        val h = Harness(this)
        try {
            h.recommendations = listOf(track("9bZkp7q19f0"), track("3JZ_D3ELwOQ"))

            // YouTube seed
            h.coordinator.selectTrackWithRadio(track("dQw4w9WgXcQ"))
            advanceUntilIdle()

            assertEquals(
                PlaybackQueueContextType.TRACK_RADIO,
                h.coordinator.uiState.value.queueContext.type
            )
            assertEquals("youtube:dQw4w9WgXcQ", h.coordinator.uiState.value.queueContext.id)
            assertEquals(listOf("dQw4w9WgXcQ"), h.radioCalls)
            assertEquals(3, h.coordinator.queueItems().size)
            assertEquals("dQw4w9WgXcQ", h.coordinator.queueItems()[0].mediaId.substringAfter(':'))

            // Media3 seed
            h.modalities["kJQP7kiw5Fk"] = "LICENSED STREAM"
            h.coordinator.selectTrackWithRadio(track("kJQP7kiw5Fk"))
            advanceUntilIdle()

            assertEquals(
                PlaybackQueueContextType.TRACK_RADIO,
                h.coordinator.uiState.value.queueContext.type
            )
            assertEquals("youtube:kJQP7kiw5Fk", h.coordinator.uiState.value.queueContext.id)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun selectTrackWithRadioReplacesPreviousMixContextAndNeverRevertsToMix() = runTest {
        val h = Harness(this)
        try {
            h.coordinator.selectCatalogContext(
                tracks = listOf(track("dQw4w9WgXcQ"), track("9bZkp7q19f0")),
                startIndex = 0,
                context = PlaybackQueueContext(PlaybackQueueContextType.MIX, id = RECOMMENDATION_SHELF_ID_DAILY_MIX)
            )
            advanceUntilIdle()
            assertEquals(PlaybackQueueContextType.MIX, h.coordinator.uiState.value.queueContext.type)

            h.recommendations = listOf(track("kJQP7kiw5Fk"))
            h.coordinator.selectTrackWithRadio(track("3JZ_D3ELwOQ"))
            advanceUntilIdle()

            assertEquals(PlaybackQueueContextType.TRACK_RADIO, h.coordinator.uiState.value.queueContext.type)
            assertNotEquals(PlaybackQueueContextType.MIX, h.coordinator.uiState.value.queueContext.type)
            assertEquals(
                listOf("youtube:3JZ_D3ELwOQ", "youtube:kJQP7kiw5Fk"),
                h.coordinator.queueItems().map { it.mediaId }
            )
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun enqueueTrackKeepsExistingContextAndDoesNotStartRadio() = runTest {
        val h = Harness(this)
        try {
            h.coordinator.selectCatalogContext(
                tracks = listOf(track("dQw4w9WgXcQ")),
                startIndex = 0,
                context = PlaybackQueueContext(PlaybackQueueContextType.MIX, id = RECOMMENDATION_SHELF_ID_DAILY_MIX)
            )
            advanceUntilIdle()

            h.coordinator.enqueueTrack(track("9bZkp7q19f0"))
            advanceUntilIdle()

            assertTrue(h.radioCalls.isEmpty())
            assertEquals(PlaybackQueueContextType.MIX, h.coordinator.uiState.value.queueContext.type)
            assertEquals(2, h.coordinator.queueItems().size)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun trackRadioContinuationUsesInitialSeedAndExcludesPrefilledTracks() = runTest {
        val h = Harness(this)
        try {
            h.recommendations = listOf(track("9bZkp7q19f0"))
            h.coordinator.selectTrackWithRadio(track("dQw4w9WgXcQ"))
            advanceUntilIdle()

            assertEquals(2, h.coordinator.queueItems().size)
            assertEquals(listOf("dQw4w9WgXcQ"), h.radioCalls)

            // Avança para a última faixa (9bZkp7q19f0) e pede continuação.
            assertTrue(h.coordinator.playAt(1))
            advanceUntilIdle()
            h.recommendations = listOf(track("3JZ_D3ELwOQ"))
            h.coordinator.skipToNext()
            advanceUntilIdle()

            // A segunda chamada DEVE usar o seed original (dQw4w9WgXcQ), não a última faixa!
            assertEquals(listOf("dQw4w9WgXcQ", "dQw4w9WgXcQ"), h.radioCalls)
            assertEquals(PlaybackQueueContextType.TRACK_RADIO, h.coordinator.uiState.value.queueContext.type)
        } finally {
            h.coordinator.release()
        }
    }
}
