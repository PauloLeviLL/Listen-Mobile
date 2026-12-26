package com.paulolevill.listen.mobile.playback

import androidx.media3.common.Player
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.TrackRecommendationsSource
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse
import com.paulolevill.listen.mobile.data.remote.dto.TrackRadioResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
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
class PlaybackSessionCoordinatorRadioTest {

    @Test
    fun nextManualQueueItemPlaysOnEndWithoutRequestingRecommendations() = runTest {
        val h = Harness(this)
        try {
            val first = h.media3Item("m1")
            val second = h.youtubeItem("y2")
            assertTrue(h.coordinator.setQueue(listOf(first, second), startIndex = 0))
            advanceUntilIdle()

            h.endCurrentMedia3(first)
            advanceUntilIdle()

            assertTrue(h.requests.isEmpty())
            assertEquals("youtube:y2", h.coordinator.currentItem()?.itemId)
            assertEquals(ActivePlaybackModality.YOUTUBE_EMBED, h.coordinator.uiState.value.modality)
            assertEquals(listOf("y2"), h.adapters.single().loadedTracks.map { it.externalId })
            assertEquals(2, h.coordinator.queueItems().size)
            assertEquals(PlaybackQueueOrigin.MANUAL, h.coordinator.queueItems()[1].origin)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun endingLastTrackRequestsRecommendationsAndStartsValidOnesAutomatically() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(catalogTrack("rec-1"))
                )
            }
            val seed = h.media3Item("m1")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            h.endCurrentMedia3(seed)
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            val request = h.requests.single()
            assertEquals("youtube", request.provider)
            assertEquals("m1", request.externalId)
            assertEquals(20, request.limit)
            assertNotNull(request.sessionId)
            assertTrue(request.exclude.contains("youtube::m1"))

            val items = h.coordinator.queueItems()
            assertEquals(listOf("youtube:m1", "youtube:rec-1"), items.map { it.mediaId })
            assertEquals(PlaybackQueueOrigin.MANUAL, items[0].origin)
            assertEquals(PlaybackQueueOrigin.RECOMMENDED, items[1].origin)
            assertEquals("youtube:rec-1", h.coordinator.currentItem()?.itemId)
            assertEquals(ActivePlaybackModality.YOUTUBE_EMBED, h.coordinator.uiState.value.modality)
            assertEquals(listOf("rec-1"), h.adapters.single().loadedTracks.map { it.externalId })
            assertNull(h.media3.active)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun radioRequestUsesPlayedTrackIdentifiersAndMetadataNotSearchText() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = emptyList()
                )
            }
            val seed = h.media3Item(
                externalId = "reference-42",
                title = "lofi para estudar prova de historia",
                artist = "Artista da faixa reproduzida"
            )
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            h.endCurrentMedia3(seed)
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            val request = h.requests.single()
            assertEquals("youtube", request.provider)
            assertEquals("reference-42", request.externalId)
            assertEquals(20, request.limit)
            assertFalse(request.exclude.any { it.contains("estudar", ignoreCase = true) })
            assertTrue(request.exclude.contains("youtube::reference-42"))
            assertEquals(1, h.coordinator.queueItems().size)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun newUserSelectionChangesReferenceAndRadioSession() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = emptyList()
                )
            }
            h.coordinator.selectCatalogTrack(catalogTrack("first-ref"))
            advanceUntilIdle()
            val firstAdapter = h.adapters.single()
            firstAdapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = firstAdapter.loadedTracks.last(),
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()
            assertEquals("first-ref", h.requests.single().externalId)

            h.coordinator.selectCatalogTrack(catalogTrack("second-ref"))
            advanceUntilIdle()
            val secondTrack = firstAdapter.loadedTracks.last()
            assertEquals("second-ref", secondTrack.externalId)
            firstAdapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = secondTrack,
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()

            assertEquals(2, h.requests.size)
            assertEquals("first-ref", h.requests[0].externalId)
            assertEquals("second-ref", h.requests[1].externalId)
            assertNotEquals(h.requests[0].sessionId, h.requests[1].sessionId)
            assertEquals("youtube:second-ref", h.coordinator.currentItem()?.itemId)
            assertEquals(1, h.coordinator.queueItems().size)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun recommendedTrackBecomesNextReferenceWhenDepleted() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { request ->
                when (request.externalId) {
                    "seed-1" -> radioSuccess(
                        seedExternalId = request.externalId,
                        sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                        recommendations = listOf(catalogTrack("rec-1"))
                    )
                    "rec-1" -> radioSuccess(
                        seedExternalId = request.externalId,
                        sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                        recommendations = listOf(catalogTrack("rec-2"))
                    )
                    else -> radioSuccess(
                        seedExternalId = request.externalId,
                        sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                        recommendations = emptyList()
                    )
                }
            }
            assertTrue(h.coordinator.setQueue(listOf(h.youtubeItem("seed-1"))))
            advanceUntilIdle()
            val adapter = h.adapters.single()

            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = adapter.loadedTracks.last(),
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()
            assertEquals("youtube:rec-1", h.coordinator.currentItem()?.itemId)

            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = adapter.loadedTracks.last(),
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()

            assertEquals(2, h.requests.size)
            assertEquals("seed-1", h.requests[0].externalId)
            assertEquals("rec-1", h.requests[1].externalId)
            assertEquals(h.requests[0].sessionId, h.requests[1].sessionId)
            assertEquals(
                listOf("youtube:seed-1", "youtube:rec-1", "youtube:rec-2"),
                h.coordinator.queueItems().map { it.mediaId }
            )
            assertEquals(
                listOf("seed-1", "rec-1", "rec-2"),
                adapter.loadedTracks.map { it.externalId }
            )
            assertEquals(
                listOf(
                    PlaybackQueueOrigin.MANUAL,
                    PlaybackQueueOrigin.RECOMMENDED,
                    PlaybackQueueOrigin.RECOMMENDED
                ),
                h.coordinator.queueItems().map { it.origin }
            )
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun duplicateRecommendationsAndTracksAlreadyInQueueAreIgnored() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(
                        catalogTrack("m1"),
                        catalogTrack("m2"),
                        catalogTrack("rec-1"),
                        catalogTrack("rec-1")
                    )
                )
            }
            val queued = h.media3Item("m1")
            val current = h.youtubeItem("m2")
            assertTrue(h.coordinator.setQueue(listOf(queued, current), startIndex = 1))
            advanceUntilIdle()
            val adapter = h.adapters.single()

            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = adapter.loadedTracks.last(),
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals(
                setOf("youtube::m1", "youtube::m2"),
                h.requests.single().exclude.filter { it == "youtube::m1" || it == "youtube::m2" }.toSet()
            )
            assertEquals(
                listOf("youtube:m1", "youtube:m2", "youtube:rec-1"),
                h.coordinator.queueItems().map { it.mediaId }
            )
            assertEquals("youtube:rec-1", h.coordinator.currentItem()?.itemId)
            assertEquals(PlaybackQueueOrigin.MANUAL, h.coordinator.queueItems()[0].origin)
            assertEquals(PlaybackQueueOrigin.MANUAL, h.coordinator.queueItems()[1].origin)
            assertEquals(PlaybackQueueOrigin.RECOMMENDED, h.coordinator.queueItems()[2].origin)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun alreadyPlayedDeliveredAndSeedTracksAreNotRepeated() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { request ->
                if (request.externalId == "m1") {
                    radioSuccess(
                        seedExternalId = request.externalId,
                        sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                        recommendations = listOf(catalogTrack("rec-1"))
                    )
                } else {
                    radioSuccess(
                        seedExternalId = request.externalId,
                        sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                        recommendations = listOf(
                            catalogTrack("m1"),
                            catalogTrack("rec-1"),
                            catalogTrack("rec-2")
                        )
                    )
                }
            }
            val seed = h.media3Item("m1")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()
            h.endCurrentMedia3(seed)
            advanceUntilIdle()
            assertEquals("youtube:rec-1", h.coordinator.currentItem()?.itemId)

            val adapter = h.adapters.single()
            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = adapter.loadedTracks.last(),
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()

            assertEquals(2, h.requests.size)
            assertEquals("rec-1", h.requests[1].externalId)
            assertEquals(
                listOf("youtube:m1", "youtube:rec-1", "youtube:rec-2"),
                h.coordinator.queueItems().map { it.mediaId }
            )
            assertEquals("youtube:rec-2", h.coordinator.currentItem()?.itemId)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun seedItselfIsNeverReaddedAsImmediateRepetition() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(
                        catalogTrack("seed-only"),
                        catalogTrack("seed-only")
                    )
                )
            }
            val seed = h.media3Item("seed-only")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            h.endCurrentMedia3(seed)
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals(1, h.coordinator.queueItems().size)
            assertEquals("youtube:seed-only", h.coordinator.currentItem()?.itemId)
            assertEquals(PlaybackStatus.ENDED, h.coordinator.uiState.value.playbackStatus)
            assertEquals(listOf("youtube:seed-only"), h.media3.startedItems.map { it.mediaId })
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun unavailableRecommendationsAreSkippedAndNotResolvedAgain() = runTest {
        val h = Harness(this)
        try {
            h.resolver["unavailable-1"] = ResolveSpec.UNAVAILABLE
            h.resolver["unavailable-2"] = ResolveSpec.UNAVAILABLE
            h.source.handler = { request ->
                if (request.externalId == "m1") {
                    radioSuccess(
                        seedExternalId = request.externalId,
                        sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                        recommendations = listOf(
                            catalogTrack("unavailable-1"),
                            catalogTrack("valid-1"),
                            catalogTrack("unavailable-2")
                        )
                    )
                } else {
                    radioSuccess(
                        seedExternalId = request.externalId,
                        sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                        recommendations = listOf(
                            catalogTrack("unavailable-1"),
                            catalogTrack("valid-2")
                        )
                    )
                }
            }
            val seed = h.media3Item("m1")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()
            h.endCurrentMedia3(seed)
            advanceUntilIdle()

            assertEquals(
                listOf("youtube:m1", "youtube:valid-1"),
                h.coordinator.queueItems().map { it.mediaId }
            )
            assertEquals("youtube:valid-1", h.coordinator.currentItem()?.itemId)
            assertEquals(1, h.resolveCalls.count { it == "unavailable-1" })

            val adapter = h.adapters.single()
            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = adapter.loadedTracks.last(),
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()

            assertEquals(
                listOf("youtube:m1", "youtube:valid-1", "youtube:valid-2"),
                h.coordinator.queueItems().map { it.mediaId }
            )
            assertEquals("youtube:valid-2", h.coordinator.currentItem()?.itemId)
            assertEquals(1, h.resolveCalls.count { it == "unavailable-1" })
            assertTrue(h.requests[1].exclude.contains("youtube::unavailable-1"))
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun networkFailureStopsWithoutHangingOrAutomaticRetryLoop() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { ApiResult.NetworkError("Sem conexão") }
            val seed = h.media3Item("m1")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            h.endCurrentMedia3(seed)
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals(1, h.coordinator.queueItems().size)
            assertEquals("youtube:m1", h.coordinator.currentItem()?.itemId)
            assertEquals(PlaybackStatus.ENDED, h.coordinator.uiState.value.playbackStatus)
            assertTrue(h.adapters.isEmpty())

            // O usuário consegue seguir normalmente com uma nova seleção manual.
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(catalogTrack("rec-after"))
                )
            }
            h.coordinator.selectCatalogTrack(catalogTrack("manual-after"))
            advanceUntilIdle()
            val adapter = h.adapters.single()
            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = adapter.loadedTracks.last(),
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()

            assertEquals(2, h.requests.size)
            assertEquals("manual-after", h.requests[1].externalId)
            assertEquals("youtube:rec-after", h.coordinator.currentItem()?.itemId)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun lateResponseFromPreviousSessionCannotAffectNewSelection() = runTest {
        val h = Harness(this)
        try {
            val pendingResponse = CompletableDeferred<ApiResult<TrackRadioResponse>>()
            h.source.handler = { pendingResponse.await() }
            val seed = h.media3Item("old-ref")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            h.endCurrentMedia3(seed)
            runCurrent()
            assertEquals(1, h.requests.size)
            assertEquals("old-ref", h.requests.single().externalId)
            assertNull(h.coordinator.currentItem()?.takeIf { it.itemId == "youtube:new-ref" })

            h.coordinator.selectCatalogTrack(catalogTrack("new-ref"))
            advanceUntilIdle()
            assertEquals("youtube:new-ref", h.coordinator.currentItem()?.itemId)

            pendingResponse.complete(
                radioSuccess(
                    seedExternalId = "old-ref",
                    recommendations = listOf(catalogTrack("stale-rec"))
                )
            )
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals(
                listOf("youtube:new-ref"),
                h.coordinator.queueItems().map { it.mediaId }
            )
            assertEquals("youtube:new-ref", h.coordinator.currentItem()?.itemId)
            assertFalse(
                h.adapters.flatMap { adapter -> adapter.loadedTracks }
                    .any { it.externalId == "stale-rec" }
            )
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun youtubeEndedEventRequestsAndAdvancesAutomatically() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(catalogTrack("yt-rec"))
                )
            }
            val seed = h.youtubeItem("yt-seed")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()
            val adapter = h.adapters.single()

            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = adapter.loadedTracks.last(),
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals("youtube", h.requests.single().provider)
            assertEquals("yt-seed", h.requests.single().externalId)
            assertEquals(
                listOf("youtube:yt-seed", "youtube:yt-rec"),
                h.coordinator.queueItems().map { it.mediaId }
            )
            assertEquals("youtube:yt-rec", h.coordinator.currentItem()?.itemId)
            assertEquals(
                listOf("yt-seed", "yt-rec"),
                adapter.loadedTracks.map { it.externalId }
            )
            assertEquals(PlaybackQueueOrigin.RECOMMENDED, h.coordinator.queueItems()[1].origin)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun media3EndedEventRequestsAndAdvancesAutomatically() = runTest {
        val h = Harness(this)
        try {
            h.resolver["m-rec"] = ResolveSpec.MEDIA3
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(catalogTrack("m-rec"))
                )
            }
            val seed = h.media3Item("m-seed")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            h.endCurrentMedia3(seed)
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals("m-seed", h.requests.single().externalId)
            assertEquals(
                listOf("youtube:m-seed", "youtube:m-rec"),
                h.coordinator.queueItems().map { it.mediaId }
            )
            assertEquals("youtube:m-rec", h.coordinator.currentItem()?.itemId)
            assertEquals(ActivePlaybackModality.MEDIA3, h.coordinator.uiState.value.modality)
            assertEquals(
                listOf("youtube:m-seed", "youtube:m-rec"),
                h.media3.startedItems.map { it.mediaId }
            )
            assertTrue(h.adapters.isEmpty())
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun mixedManualAndRecommendedQueueKeepsOrderAndSingleActivePlayer() = runTest {
        val h = Harness(this)
        try {
            h.resolver["mix-rec"] = ResolveSpec.MEDIA3
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(catalogTrack("mix-rec"))
                )
            }
            val first = h.media3Item("mix-m1")
            val second = h.youtubeItem("mix-y2")
            assertTrue(h.coordinator.setQueue(listOf(first, second), startIndex = 0))
            advanceUntilIdle()

            h.endCurrentMedia3(first)
            advanceUntilIdle()
            assertTrue(h.requests.isEmpty())
            assertEquals("youtube:mix-y2", h.coordinator.currentItem()?.itemId)
            assertEquals(ActivePlaybackModality.YOUTUBE_EMBED, h.coordinator.uiState.value.modality)
            assertNoConcurrentPlayback(h)

            val adapter = h.adapters.single()
            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = adapter.loadedTracks.last(),
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals("mix-y2", h.requests.single().externalId)
            assertEquals(
                listOf("youtube:mix-m1", "youtube:mix-y2", "youtube:mix-rec"),
                h.coordinator.queueItems().map { it.mediaId }
            )
            assertEquals(
                listOf(
                    PlaybackQueueOrigin.MANUAL,
                    PlaybackQueueOrigin.MANUAL,
                    PlaybackQueueOrigin.RECOMMENDED
                ),
                h.coordinator.queueItems().map { it.origin }
            )
            assertEquals("youtube:mix-rec", h.coordinator.currentItem()?.itemId)
            assertEquals(ActivePlaybackModality.MEDIA3, h.coordinator.uiState.value.modality)
            assertTrue(adapter.released)
            assertNull(h.coordinator.youTubeAdapter.value)
            assertEquals("youtube:mix-rec", h.media3.active?.mediaId)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun duplicateMedia3EndedEventsRequestAndAdvanceOnlyOnce() = runTest {
        val h = Harness(this)
        try {
            val pendingResponse = CompletableDeferred<ApiResult<TrackRadioResponse>>()
            h.source.handler = { pendingResponse.await() }
            val seed = h.media3Item("dup-m")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()
            val token = h.coordinator.uiState.value.playbackSessionToken
            h.coordinator.updateMedia3Playback(
                mediaId = seed.mediaId,
                playbackState = Player.STATE_READY,
                isPlaying = true,
                playbackSessionToken = token
            )
            repeat(2) {
                h.coordinator.updateMedia3Playback(
                    mediaId = seed.mediaId,
                    playbackState = Player.STATE_ENDED,
                    isPlaying = false,
                    playbackSessionToken = token
                )
            }
            runCurrent()
            assertEquals(1, h.requests.size)

            pendingResponse.complete(
                radioSuccess(
                    seedExternalId = "dup-m",
                    recommendations = listOf(
                        catalogTrack("dup-rec-1"),
                        catalogTrack("dup-rec-2")
                    )
                )
            )
            advanceUntilIdle()

            val items = h.coordinator.queueItems()
            assertEquals(
                listOf("youtube:dup-m", "youtube:dup-rec-1", "youtube:dup-rec-2"),
                items.map { it.mediaId }
            )
            assertEquals("youtube:dup-rec-1", h.coordinator.currentItem()?.itemId)
            assertEquals(1, h.coordinator.uiState.value.currentIndex)
            assertEquals(1, h.requests.size)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun duplicateYouTubeEndedEventsRequestAndAdvanceOnlyOnce() = runTest {
        val h = Harness(this)
        try {
            val pendingResponse = CompletableDeferred<ApiResult<TrackRadioResponse>>()
            h.source.handler = { pendingResponse.await() }
            val seed = h.youtubeItem("dup-y")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()
            val adapter = h.adapters.single()
            val track = adapter.loadedTracks.last()

            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = track,
                    status = YouTubeEmbedPlaybackStatus.ENDED,
                    positionMs = 90_000L
                )
            )
            runCurrent()
            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = track,
                    status = YouTubeEmbedPlaybackStatus.ENDED,
                    positionMs = 90_001L
                )
            )
            runCurrent()
            assertEquals(1, h.requests.size)

            pendingResponse.complete(
                radioSuccess(
                    seedExternalId = "dup-y",
                    recommendations = listOf(
                        catalogTrack("dup-y-rec-1"),
                        catalogTrack("dup-y-rec-2")
                    )
                )
            )
            advanceUntilIdle()

            assertEquals(
                listOf("dup-y-rec-1"),
                adapter.loadedTracks.drop(1).map { it.externalId }
            )
            assertEquals("youtube:dup-y-rec-1", h.coordinator.currentItem()?.itemId)
            assertEquals(1, h.coordinator.uiState.value.currentIndex)
            assertEquals(1, h.requests.size)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun emptyRecommendationsStopWithoutRetryingOrInventingContent() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = emptyList(),
                    hasMore = true,
                    hasCandidatesToProcess = true
                )
            }
            val seed = h.media3Item("no-rec")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()
            val token = h.coordinator.uiState.value.playbackSessionToken
            h.coordinator.updateMedia3Playback(
                mediaId = seed.mediaId,
                playbackState = Player.STATE_READY,
                isPlaying = true,
                playbackSessionToken = token
            )
            h.coordinator.updateMedia3Playback(
                mediaId = seed.mediaId,
                playbackState = Player.STATE_ENDED,
                isPlaying = false,
                playbackSessionToken = token
            )
            h.coordinator.updateMedia3Playback(
                mediaId = seed.mediaId,
                playbackState = Player.STATE_ENDED,
                isPlaying = false,
                playbackSessionToken = token
            )
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals(1, h.coordinator.queueItems().size)
            assertEquals("youtube:no-rec", h.coordinator.currentItem()?.itemId)
            assertEquals(PlaybackStatus.ENDED, h.coordinator.uiState.value.playbackStatus)
            assertEquals(
                listOf("youtube:no-rec"),
                h.media3.startedItems.map { it.mediaId }
            )
            assertTrue(h.adapters.isEmpty())
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun pauseDuringPendingRadioRequestDiscardsLateRecommendations() = runTest {
        val h = Harness(this)
        try {
            val pendingResponse = CompletableDeferred<ApiResult<TrackRadioResponse>>()
            h.source.handler = { pendingResponse.await() }
            val seed = h.media3Item("pause-ref")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            h.endCurrentMedia3(seed)
            runCurrent()
            assertEquals(1, h.requests.size)

            h.coordinator.pause()
            pendingResponse.complete(
                radioSuccess(
                    seedExternalId = "pause-ref",
                    recommendations = listOf(catalogTrack("late-rec"))
                )
            )
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals(1, h.coordinator.queueItems().size)
            assertEquals("youtube:pause-ref", h.coordinator.currentItem()?.itemId)
            assertTrue(
                h.media3.startedItems.none { it.mediaId == "youtube:late-rec" }
            )
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun multimedia3FailuresDuringCandidateResolutionDoNotBlockValidFallback() = runTest {
        val h = Harness(this)
        try {
            h.resolver["invalid-response"] = ResolveSpec.INVALID_RESPONSE
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(
                        catalogTrack("invalid-response"),
                        catalogTrack("fallback-rec")
                    )
                )
            }
            val seed = h.media3Item("m-invalid")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            h.endCurrentMedia3(seed)
            advanceUntilIdle()

            assertEquals(
                listOf("youtube:m-invalid", "youtube:fallback-rec"),
                h.coordinator.queueItems().map { it.mediaId }
            )
            assertEquals("youtube:fallback-rec", h.coordinator.currentItem()?.itemId)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun skipToNextWithMultipleItemsInQueueAdvancesNormallyWithoutRadioRequest() = runTest {
        val h = Harness(this)
        try {
            val first = h.media3Item("m1")
            val second = h.youtubeItem("y2")
            val third = h.media3Item("m3")
            assertTrue(h.coordinator.setQueue(listOf(first, second, third), startIndex = 0))
            advanceUntilIdle()

            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()

            assertTrue(h.requests.isEmpty())
            assertEquals("youtube:y2", h.coordinator.currentItem()?.itemId)
            assertEquals(1, h.coordinator.uiState.value.currentIndex)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun skipToNextOnSingleTrackStartsTrackRadioWithoutInterruptingOrDuplicating() = runTest {
        val h = Harness(this)
        try {
            val gate = CompletableDeferred<ApiResult<TrackRadioResponse>>()
            h.source.handler = { gate.await() }

            val single = h.media3Item("only-1")
            assertTrue(h.coordinator.setQueue(listOf(single)))
            advanceUntilIdle()
            val token = h.coordinator.uiState.value.playbackSessionToken
            h.coordinator.updateMedia3Playback(
                mediaId = single.mediaId,
                playbackState = Player.STATE_READY,
                isPlaying = true,
                playbackSessionToken = token
            )

            assertTrue(h.coordinator.skipToNext())
            runCurrent()
            // Segunda chamada enquanto a solicitação está em andamento não dispara requisição duplicada.
            assertTrue(h.coordinator.skipToNext())
            runCurrent()

            assertEquals(1, h.requests.size)
            assertEquals("only-1", h.requests.single().externalId)
            // Reprodução atual não é interrompida enquanto aguarda recomendações.
            assertEquals(single.mediaId, h.media3.active?.mediaId)
            assertTrue(h.coordinator.uiState.value.isPlaying)
            assertEquals(PlaybackStatus.PLAYING, h.coordinator.uiState.value.playbackStatus)

            gate.complete(
                radioSuccess(
                    seedExternalId = "only-1",
                    sessionId = h.requests.single().sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(catalogTrack("rec-next"))
                )
            )
            advanceUntilIdle()

            assertEquals(listOf("youtube:only-1", "youtube:rec-next"), h.coordinator.queueItems().map { it.mediaId })
            assertEquals("youtube:rec-next", h.coordinator.currentItem()?.itemId)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun manualTrackAddedDuringPendingRadioRequestTakesPriorityOverRecommendations() = runTest {
        val h = Harness(this)
        try {
            val gate = CompletableDeferred<ApiResult<TrackRadioResponse>>()
            h.source.handler = { gate.await() }

            val seed = h.media3Item("seed-1")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            assertTrue(h.coordinator.skipToNext())
            runCurrent()
            assertEquals(1, h.requests.size)

            val manualNext = h.youtubeItem("manual-next")
            assertTrue(h.coordinator.addToQueue(manualNext))
            assertEquals(listOf("youtube:seed-1", "youtube:manual-next"), h.coordinator.queueItems().map { it.mediaId })

            gate.complete(
                radioSuccess(
                    seedExternalId = "seed-1",
                    sessionId = h.requests.single().sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(catalogTrack("rec-ignored"))
                )
            )
            advanceUntilIdle()

            assertEquals("youtube:manual-next", h.coordinator.currentItem()?.itemId)
            assertEquals(listOf("youtube:seed-1", "youtube:manual-next"), h.coordinator.queueItems().map { it.mediaId })
            assertTrue(h.resolveCalls.isEmpty())
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun skipToPreviousPlaysPreviousWhenAvailable() = runTest {
        val h = Harness(this)
        try {
            val first = h.media3Item("m1")
            val second = h.youtubeItem("y2")
            assertTrue(h.coordinator.setQueue(listOf(first, second), startIndex = 1))
            advanceUntilIdle()

            assertTrue(h.coordinator.skipToPrevious())
            advanceUntilIdle()

            assertEquals("youtube:m1", h.coordinator.currentItem()?.itemId)
            assertEquals(0, h.coordinator.uiState.value.currentIndex)
            assertEquals(ActivePlaybackModality.MEDIA3, h.coordinator.uiState.value.modality)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun skipToPreviousOnFirstMedia3TrackRestartsAtZeroWithoutChangingQueueOrRadioSession() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = emptyList()
                )
            }
            val first = h.media3Item("m1")
            val second = h.youtubeItem("y2")
            assertTrue(h.coordinator.setQueue(listOf(first, second), startIndex = 0))
            advanceUntilIdle()
            h.coordinator.updateMedia3Playback(
                mediaId = first.mediaId,
                playbackState = Player.STATE_READY,
                isPlaying = true,
                positionMs = 45_000L,
                playbackSessionToken = h.coordinator.uiState.value.playbackSessionToken
            )

            assertTrue(h.coordinator.skipToPrevious())
            advanceUntilIdle()

            assertEquals(listOf(0L), h.media3.seekCalls)
            assertEquals(0L, h.coordinator.uiState.value.positionMs)
            assertEquals(0, h.coordinator.uiState.value.currentIndex)
            assertEquals(listOf("youtube:m1", "youtube:y2"), h.coordinator.queueItems().map { it.mediaId })

            // Sessão de rádio não é recriada nem reiniciada pelo reinício da faixa.
            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()
            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()
            assertEquals(1, h.requests.size)
            assertNotNull(h.requests.single().sessionId)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun skipToPreviousOnFirstYouTubeTrackRestartsAtZeroWithoutChangingQueueOrRadioSession() = runTest {
        val h = Harness(this)
        try {
            val first = h.youtubeItem("y1")
            assertTrue(h.coordinator.setQueue(listOf(first), startIndex = 0))
            advanceUntilIdle()
            val adapter = h.adapters.single()
            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = adapter.loadedTracks.single(),
                    status = YouTubeEmbedPlaybackStatus.PLAYING,
                    positionMs = 30_000L,
                    durationMs = 90_000L
                )
            )
            runCurrent()

            assertTrue(h.coordinator.skipToPrevious())
            advanceUntilIdle()

            assertEquals(listOf(0L), adapter.seekCalls)
            assertEquals(0L, h.coordinator.uiState.value.positionMs)
            assertEquals(0, h.coordinator.uiState.value.currentIndex)
            assertEquals(listOf("youtube:y1"), h.coordinator.queueItems().map { it.mediaId })
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun radioHttp401ReportsLoginRequiredFeedbackWithoutCorruptingPlayer() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { ApiResult.HttpError(code = 401, message = "Unauthorized") }
            val seed = h.media3Item("m1")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals(1, h.radioFeedbackMessages.size)
            assertTrue(h.radioFeedbackMessages.single().contains("conta", ignoreCase = true))
            assertEquals("youtube:m1", h.coordinator.currentItem()?.itemId)
            assertNotEquals(PlaybackStatus.ERROR, h.coordinator.uiState.value.playbackStatus)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun radioHttp403ReportsUnauthorizedFeedbackWithoutRetryLoop() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { ApiResult.HttpError(code = 403, message = "Forbidden") }
            val seed = h.media3Item("m1")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            h.endCurrentMedia3(seed)
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals(1, h.radioFeedbackMessages.size)
            assertTrue(h.radioFeedbackMessages.single().contains("autorizada", ignoreCase = true))
            assertEquals("youtube:m1", h.coordinator.currentItem()?.itemId)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun radioHttp503AndTemporarilyUnavailableReportExplicitFeedback() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { ApiResult.HttpError(code = 503, message = "Service Unavailable") }
            val seed = h.media3Item("m1")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()

            assertEquals(1, h.radioFeedbackMessages.size)
            assertTrue(h.radioFeedbackMessages.single().contains("temporariamente", ignoreCase = true))

            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = emptyList(),
                    temporarilyUnavailable = true
                )
            }
            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()

            assertEquals(2, h.radioFeedbackMessages.size)
            assertTrue(h.radioFeedbackMessages.last().contains("temporariamente", ignoreCase = true))
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun radioTimeoutAndNetworkErrorReportExplicitFeedbackWithoutRetryLoop() = runTest {
        val h = Harness(this)
        try {
            val seed = h.media3Item("m1")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            h.source.handler = { ApiResult.Timeout(message = "timeout") }
            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals(1, h.radioFeedbackMessages.size)
            assertTrue(h.radioFeedbackMessages.single().contains("limite", ignoreCase = true))

            h.source.handler = { ApiResult.NetworkError(message = "offline") }
            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()

            assertEquals(2, h.requests.size)
            assertEquals(2, h.radioFeedbackMessages.size)
            assertTrue(h.radioFeedbackMessages.last().contains("conexão", ignoreCase = true))
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun radioInvalidResponseReportsFeedbackWithoutCorruptingPlayer() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { ApiResult.InvalidResponse(message = "incompatible dto") }
            val seed = h.media3Item("m1")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals(1, h.radioFeedbackMessages.size)
            assertTrue(h.radioFeedbackMessages.single().contains("interpretar", ignoreCase = true))
            assertEquals("youtube:m1", h.coordinator.currentItem()?.itemId)
            assertNotEquals(PlaybackStatus.ERROR, h.coordinator.uiState.value.playbackStatus)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun allInvalidOrDuplicateRecommendationsFinishCleanlyWithoutInconsistentState() = runTest {
        val h = Harness(this)
        try {
            h.source.handler = { request ->
                radioSuccess(
                    seedExternalId = request.externalId,
                    sessionId = request.sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(
                        catalogTrack("m1"),
                        catalogTrack(externalId = "blank-title", title = "   "),
                        catalogTrack(externalId = "negative-duration", durationSeconds = -5)
                    )
                )
            }
            val seed = h.media3Item("m1")
            assertTrue(h.coordinator.setQueue(listOf(seed)))
            advanceUntilIdle()

            h.endCurrentMedia3(seed)
            advanceUntilIdle()

            assertEquals(1, h.requests.size)
            assertEquals(listOf("youtube:m1"), h.coordinator.queueItems().map { it.mediaId })
            assertEquals("youtube:m1", h.coordinator.currentItem()?.itemId)
            assertEquals(PlaybackStatus.ENDED, h.coordinator.uiState.value.playbackStatus)
            assertTrue(h.radioFeedbackMessages.isEmpty())
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun navigationDuringPendingRadioRequestCancelsAndIgnoresLateResponse() = runTest {
        val h = Harness(this)
        try {
            val gate = CompletableDeferred<ApiResult<TrackRadioResponse>>()
            h.source.handler = { gate.await() }

            val first = h.media3Item("m1")
            val second = h.media3Item("m2")
            assertTrue(h.coordinator.setQueue(listOf(first, second), startIndex = 1))
            advanceUntilIdle()

            assertTrue(h.coordinator.skipToNext())
            runCurrent()
            assertEquals(1, h.requests.size)

            assertTrue(h.coordinator.skipToPrevious())
            advanceUntilIdle()
            assertEquals("youtube:m1", h.coordinator.currentItem()?.itemId)

            gate.complete(
                radioSuccess(
                    seedExternalId = "m2",
                    sessionId = h.requests.single().sessionId ?: DEFAULT_RADIO_SESSION,
                    recommendations = listOf(catalogTrack("late-rec"))
                )
            )
            advanceUntilIdle()

            assertEquals("youtube:m1", h.coordinator.currentItem()?.itemId)
            assertEquals(listOf("youtube:m1", "youtube:m2"), h.coordinator.queueItems().map { it.mediaId })
            assertTrue(h.resolveCalls.isEmpty())
        } finally {
            h.coordinator.release()
        }
    }

    private fun Harness.endCurrentMedia3(item: PlaybackQueueItem.Media3) {
        val token = coordinator.uiState.value.playbackSessionToken
        coordinator.updateMedia3Playback(
            mediaId = item.mediaId,
            playbackState = Player.STATE_READY,
            isPlaying = true,
            playbackSessionToken = token
        )
        coordinator.updateMedia3Playback(
            mediaId = item.mediaId,
            playbackState = Player.STATE_ENDED,
            isPlaying = false,
            playbackSessionToken = token
        )
    }

    private fun assertNoConcurrentPlayback(h: Harness) {
        val activeMedia3 = if (h.media3.active != null) 1 else 0
        val activeYouTube = h.adapters.count { it.activeTrack != null && !it.released }
        assertTrue(
            "Há reprodução concorrente: media3=$activeMedia3, youtube=$activeYouTube",
            activeMedia3 + activeYouTube <= 1
        )
    }

    private data class RadioRequest(
        val provider: String,
        val externalId: String,
        val limit: Int,
        val exclude: List<String>,
        val sessionId: String?
    )

    private class RecordingRecommendationsSource(
        private val requestsLog: MutableList<RadioRequest>
    ) : TrackRecommendationsSource {
        var handler: suspend (RadioRequest) -> ApiResult<TrackRadioResponse> = {
            radioSuccess(
                seedExternalId = it.externalId,
                sessionId = it.sessionId ?: DEFAULT_RADIO_SESSION,
                recommendations = emptyList()
            )
        }

        override suspend fun getTrackRecommendations(
            provider: String,
            externalId: String,
            limit: Int,
            exclude: List<String>,
            sessionId: String?
        ): ApiResult<TrackRadioResponse> {
            val request = RadioRequest(provider, externalId, limit, exclude, sessionId)
            requestsLog += request
            return handler(request)
        }
    }

    private enum class ResolveSpec {
        EMBED,
        MEDIA3,
        UNAVAILABLE,
        INVALID_RESPONSE
    }

    private class Harness(scope: CoroutineScope) {
        val requests = mutableListOf<RadioRequest>()
        val source = RecordingRecommendationsSource(requests)
        val resolver = mutableMapOf<String, ResolveSpec>()
        val resolveCalls = mutableListOf<String>()
        val log = mutableListOf<String>()
        val adapters = mutableListOf<FakeYouTubeEmbedPlaybackAdapter>()
        val media3 = FakeMedia3(log)
        val radioFeedbackMessages = mutableListOf<String>()
        val catalog = CatalogPlaybackCoordinator(
            resolve = { request ->
                resolveCalls += request.externalId
                when (resolver[request.externalId] ?: ResolveSpec.EMBED) {
                    ResolveSpec.EMBED -> ApiResult.Success(
                        PlaybackResolutionResponse(
                            provider = request.provider,
                            externalId = request.externalId,
                            available = true,
                            modality = "YOUTUBE EMBED",
                            embedVideoId = videoIdFor(request.externalId)
                        )
                    )
                    ResolveSpec.MEDIA3 -> ApiResult.Success(
                        PlaybackResolutionResponse(
                            provider = request.provider,
                            externalId = request.externalId,
                            available = true,
                            modality = "LICENSED STREAM",
                            streamUrl = "https://audio.example/${request.externalId}.m4a"
                        )
                    )
                    ResolveSpec.UNAVAILABLE -> ApiResult.Success(
                        PlaybackResolutionResponse(
                            provider = request.provider,
                            externalId = request.externalId,
                            available = false,
                            modality = "UNAVAILABLE",
                            reason = "Faixa indisponível."
                        )
                    )
                    ResolveSpec.INVALID_RESPONSE -> ApiResult.Success(
                        PlaybackResolutionResponse(
                            provider = request.provider,
                            externalId = request.externalId,
                            available = true,
                            modality = "LICENSED STREAM",
                            streamUrl = null
                        )
                    )
                }
            }
        )
        val coordinator = PlaybackSessionCoordinator(
            catalogCoordinator = catalog,
            scope = scope,
            createYouTubeAdapter = {
                FakeYouTubeEmbedPlaybackAdapter(log).also { adapters += it }
            },
            enqueueAndPlayMedia3 = media3::start,
            stopMedia3 = media3::stop,
            playMedia3 = { media3.playCalls++ },
            pauseMedia3 = { media3.pauseCalls++ },
            seekMedia3 = {
                media3.seekCalls += it
                true
            },
            recommendationsSource = source,
            onRadioFeedback = { radioFeedbackMessages += it }
        )

        fun media3Item(
            externalId: String,
            title: String = "Título $externalId",
            artist: String = "Artista $externalId",
            modality: PlaybackModality = PlaybackModality.LICENSED_STREAM,
            occurrence: String = "youtube:$externalId"
        ) = PlaybackQueueItem.Media3(
            media = PlaybackMediaItem(
                mediaId = "youtube:$externalId",
                modality = modality,
                sourceUri = if (modality == PlaybackModality.LOCAL) {
                    "android.resource://com.paulolevill.listen.mobile/1"
                } else {
                    "https://audio.example/$externalId.m4a"
                },
                title = title,
                artist = artist,
                album = "Álbum",
                artworkUri = "https://image.example/$externalId.jpg",
                durationMs = 120_000L
            ),
            itemId = occurrence
        )

        fun youtubeItem(
            externalId: String,
            occurrence: String = "youtube:$externalId"
        ) = PlaybackQueueItem.YouTube(
            track = YouTubeEmbedTrack(
                videoId = videoIdFor(externalId),
                provider = "youtube",
                externalId = externalId,
                title = "Título $externalId",
                artist = "Artista $externalId",
                album = "Álbum",
                artworkUrl = "https://image.example/$externalId.jpg",
                durationMs = 90_000L
            ),
            itemId = occurrence
        )
    }

    private class FakeMedia3(private val log: MutableList<String>) {
        var active: PlaybackMediaItem? = null
        var playCalls = 0
        var pauseCalls = 0
        val seekCalls = mutableListOf<Long>()
        val startedItems = mutableListOf<PlaybackMediaItem>()

        fun start(item: PlaybackMediaItem): Boolean {
            log += "media3_start:${item.mediaId}"
            startedItems += item
            active = item
            return true
        }

        fun stop() {
            log += "media3_stop"
            active = null
        }
    }

    private class FakeYouTubeEmbedPlaybackAdapter(
        private val log: MutableList<String>
    ) : YouTubeEmbedPlaybackAdapter {
        private val mutableState = MutableStateFlow(YouTubeEmbedPlaybackState())
        override val state: StateFlow<YouTubeEmbedPlaybackState> = mutableState
        val loadedTracks = mutableListOf<YouTubeEmbedTrack>()
        val seekCalls = mutableListOf<Long>()
        var released = false
        var activeTrack: YouTubeEmbedTrack? = null

        override suspend fun initialize() = Unit

        override suspend fun loadTrack(track: YouTubeEmbedTrack, startPositionMs: Long) {
            loadedTracks += track
            activeTrack = track
            log += "yt_load:${track.mediaId}"
            mutableState.value = YouTubeEmbedPlaybackState(
                track = track,
                status = YouTubeEmbedPlaybackStatus.LOADING,
                durationMs = track.durationMs
            )
        }

        override suspend fun play() = Unit
        override suspend fun pause() = Unit
        override suspend fun seekTo(positionMs: Long) {
            seekCalls += positionMs
        }

        override fun release() {
            released = true
            activeTrack = null
            log += "yt_release"
            mutableState.value = YouTubeEmbedPlaybackState()
        }

        fun emitState(state: YouTubeEmbedPlaybackState) {
            mutableState.value = state
        }
    }

    private companion object {
        const val DEFAULT_RADIO_SESSION = "11111111-1111-4111-8111-111111111111"
    }
}

private fun catalogTrack(
    externalId: String,
    provider: String = "youtube",
    title: String = "Título $externalId",
    artist: String = "Artista $externalId",
    durationSeconds: Int = 180
) = YouTubeCatalogTrack(
    provider = provider,
    externalId = externalId,
    title = title,
    artist = artist,
    album = "Álbum",
    durationSeconds = durationSeconds,
    artworkUrl = "https://image.example/$externalId.jpg",
    streamUrl = ""
)

private fun videoIdFor(externalId: String): String {
    val suffix = externalId.filter { it.isLetterOrDigit() }.padEnd(8, '0').take(8)
    return "vid$suffix"
}

private fun radioSuccess(
    seedExternalId: String,
    recommendations: List<YouTubeCatalogTrack>,
    sessionId: String = "11111111-1111-4111-8111-111111111111",
    hasMore: Boolean = false,
    hasCandidatesToProcess: Boolean = false,
    temporarilyUnavailable: Boolean = false
) = ApiResult.Success(
    TrackRadioResponse(
        seed = catalogTrack(seedExternalId),
        recommendations = recommendations,
        count = recommendations.size,
        hasMore = hasMore,
        source = "listenbrainz-lb-radio",
        reason = "",
        sessionId = sessionId,
        hasCandidatesToProcess = hasCandidatesToProcess,
        temporarilyUnavailable = temporarilyUnavailable
    )
)
