package com.paulolevill.listen.mobile.playback

import androidx.media3.common.Player
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackSessionCoordinatorQueueTest {

    @Test
    fun media3OnlyQueueRoutesEveryItemToMedia3InGlobalOrder() = runTest {
        val h = Harness(this)
        try {
            val first = media3Item("first")
            val second = media3Item("second", modality = PlaybackModality.LICENSED_STREAM)

            assertTrue(h.coordinator.setQueue(listOf(first, second), startIndex = 0))

            assertEquals(ActivePlaybackModality.MEDIA3, h.coordinator.uiState.value.modality)
            assertEquals("first", h.coordinator.currentItem()?.mediaId)
            assertEquals(0, h.coordinator.uiState.value.currentIndex)
            assertEquals("first", h.media3.active?.mediaId)
            assertNoConcurrentPlayback(h)

            assertTrue(h.coordinator.skipToNext())

            assertEquals("second", h.coordinator.currentItem()?.mediaId)
            assertEquals(PlaybackModality.LICENSED_STREAM, h.media3.active?.modality)
            assertEquals(listOf("first", "second"), h.coordinator.queueItems().map { it.mediaId })
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun youtubeOnlyQueueRoutesEveryItemToEmbedAdapter() = runTest {
        val h = Harness(this)
        try {
            val first = youtubeItem("yt-1")
            val second = youtubeItem("yt-2", videoId = "M7lc1UVf-VE")

            assertTrue(h.coordinator.setQueue(listOf(first, second), startIndex = 0))
            advanceUntilIdle()

            assertEquals(ActivePlaybackModality.YOUTUBE_EMBED, h.coordinator.uiState.value.modality)
            assertEquals("youtube:yt-1", h.coordinator.currentItem()?.mediaId)
            assertTrue(h.coordinator.uiState.value.fullPlayerVisible)
            assertNull(h.media3.active)
            assertEquals(1, h.adapters.size)
            assertEquals("yt-1", h.adapters.single().loadedTracks.single().externalId)
            assertTrue(h.coordinator.uiState.value.durationMs == 90_000L)
            assertNoConcurrentPlayback(h)

            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()

            assertEquals("youtube:yt-2", h.coordinator.currentItem()?.mediaId)
            assertEquals(1, h.adapters.size)
            assertEquals(
                listOf("yt-1", "yt-2"),
                h.adapters.single().loadedTracks.map { it.externalId }
            )
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun media3ToYoutubeStopsMedia3BeforePresentingVisibleEmbed() = runTest {
        val h = Harness(this)
        try {
            assertTrue(h.coordinator.setQueue(listOf(media3Item("local-1"), youtubeItem("yt-2"))))
            advanceUntilIdle()
            assertEquals("local-1", h.media3.active?.mediaId)

            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()

            assertNull(h.media3.active)
            val stopIndex = h.log.indexOf("media3_stop")
            val loadIndex = h.log.indexOf("yt_load:youtube:yt-2")
            assertTrue(stopIndex >= 0 && loadIndex > stopIndex)
            assertEquals(ActivePlaybackModality.YOUTUBE_EMBED, h.coordinator.uiState.value.modality)
            assertTrue(h.coordinator.uiState.value.fullPlayerVisible)
            assertEquals("yt-2", h.adapters.single().loadedTracks.single().externalId)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun youtubeToMedia3ReleasesYoutubeAdapterBeforeStartingMedia3() = runTest {
        val h = Harness(this)
        try {
            assertTrue(h.coordinator.setQueue(listOf(youtubeItem("yt-1"), media3Item("stream-2"))))
            advanceUntilIdle()
            val adapter = h.adapters.single()
            assertFalse(adapter.released)

            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()

            assertTrue(adapter.released)
            assertNull(h.coordinator.youTubeAdapter.value)
            assertNull(h.coordinator.uiState.value.activeYouTubeTrack)
            assertEquals(ActivePlaybackModality.MEDIA3, h.coordinator.uiState.value.modality)
            assertEquals("stream-2", h.media3.active?.mediaId)
            val releaseIndex = h.log.indexOf("yt_release")
            val startIndex = h.log.indexOf("media3_start:stream-2")
            assertTrue(releaseIndex >= 0 && startIndex > releaseIndex)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun nextAndPreviousNavigateMixedQueueAndRespectBoundaries() = runTest {
        val h = Harness(this)
        try {
            assertTrue(h.coordinator.setQueue(listOf(media3Item("m1"), youtubeItem("y2"), media3Item("m3")), startIndex = 0))
            advanceUntilIdle()
            assertTrue(h.coordinator.skipToPrevious())
            assertEquals(listOf(0L), h.media3.seekCalls)
            assertEquals("m1", h.coordinator.currentItem()?.mediaId)

            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()
            assertEquals("youtube:y2", h.coordinator.currentItem()?.mediaId)

            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()
            assertEquals("m3", h.coordinator.currentItem()?.mediaId)
            assertFalse(h.coordinator.skipToNext())
            assertEquals("m3", h.coordinator.currentItem()?.mediaId)

            assertTrue(h.coordinator.skipToPrevious())
            advanceUntilIdle()
            assertEquals("youtube:y2", h.coordinator.currentItem()?.mediaId)

            assertTrue(h.coordinator.skipToPrevious())
            advanceUntilIdle()
            assertEquals("m1", h.coordinator.currentItem()?.mediaId)
            assertTrue(h.coordinator.skipToPrevious())
            assertEquals(listOf(0L, 0L), h.media3.seekCalls)
            assertEquals("m1", h.coordinator.currentItem()?.mediaId)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun insertAndRemoveUpdateQueueWhilePreservingCurrentSelection() = runTest {
        val h = Harness(this)
        try {
            val first = media3Item("m1")
            val second = media3Item("m2")
            val inserted = youtubeItem("y3")
            assertTrue(h.coordinator.setQueue(listOf(first, second), startIndex = 0))
            advanceUntilIdle()

            assertTrue(h.coordinator.insert(1, inserted))
            assertEquals(
                listOf("m1", "youtube:y3", "m2"),
                h.coordinator.queueItems().map { it.mediaId }
            )
            assertEquals(first.itemId, h.coordinator.currentItem()?.itemId)
            assertEquals(0, h.coordinator.uiState.value.currentIndex)

            assertTrue(h.coordinator.playAt(2))
            advanceUntilIdle()
            assertEquals("m2", h.coordinator.currentItem()?.mediaId)

            assertTrue(h.coordinator.removeAt(0))
            assertEquals("m2", h.coordinator.currentItem()?.mediaId)
            assertEquals(1, h.coordinator.uiState.value.currentIndex)
            assertEquals(listOf("youtube:y3", "m2"), h.coordinator.queueItems().map { it.mediaId })

            assertTrue(h.coordinator.removeAt(1))
            assertEquals(listOf("youtube:y3"), h.coordinator.queueItems().map { it.mediaId })
            assertEquals("youtube:y3", h.coordinator.currentItem()?.mediaId)
            advanceUntilIdle()

            assertTrue(h.coordinator.removeItem(h.coordinator.currentItem()!!.itemId))
            assertTrue(h.coordinator.queueItems().isEmpty())
            assertEquals(ActivePlaybackModality.NONE, h.coordinator.uiState.value.modality)
            assertNull(h.coordinator.uiState.value.currentItem)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun globalOrderIsAuthoritativeAcrossAllQueueMutations() = runTest {
        val h = Harness(this)
        try {
            val a = media3Item("a")
            val b = youtubeItem("b")
            val c = media3Item("c")
            val d = youtubeItem("d")
            assertTrue(h.coordinator.setQueue(listOf(a, b, c), startIndex = 1))
            advanceUntilIdle()
            assertEquals(listOf("a", "youtube:b", "c"), h.coordinator.queueItems().map { it.mediaId })

            assertTrue(h.coordinator.insert(1, d))
            assertTrue(h.coordinator.removeAt(0))
            assertEquals(listOf("youtube:d", "youtube:b", "c"), h.coordinator.queueItems().map { it.mediaId })
            assertEquals("youtube:b", h.coordinator.currentItem()?.mediaId)

            assertEquals(1, h.coordinator.uiState.value.currentIndex)
            assertEquals(listOf("youtube:d", "youtube:b", "c"), h.coordinator.uiState.value.queue.map { it.mediaId })
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun stableIdentitySurvivesDuplicateContentAndQueueChanges() = runTest {
        val h = Harness(this)
        try {
            val first = media3Item("same", occurrence = "occurrence-a")
            val duplicate = media3Item("same", occurrence = "occurrence-b")
            val middle = youtubeItem("middle", occurrence = "occurrence-c")
            assertTrue(h.coordinator.setQueue(listOf(first, middle, duplicate), startIndex = 0))
            advanceUntilIdle()

            val identityBefore = h.coordinator.queueItems().map { it.itemId }
            assertEquals(listOf("occurrence-a", "occurrence-c", "occurrence-b"), identityBefore)
            assertEquals("same", duplicate.mediaId)
            assertEquals("same", first.mediaId)

            assertTrue(h.coordinator.skipToNext())
            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()
            assertEquals("occurrence-b", h.coordinator.currentItem()?.itemId)
            assertEquals("same", h.coordinator.currentItem()?.mediaId)

            assertTrue(h.coordinator.removeAt(0))
            assertEquals("occurrence-b", h.coordinator.currentItem()?.itemId)
            assertEquals(listOf("occurrence-c", "occurrence-b"), h.coordinator.queueItems().map { it.itemId })
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun staleEventsFromOldModalityOrSelectionAreIgnored() = runTest {
        val h = Harness(this)
        try {
            assertTrue(h.coordinator.setQueue(listOf(youtubeItem("old-yt"), media3Item("new-m3"))))
            advanceUntilIdle()
            val oldAdapter = h.adapters.single()
            val oldToken = h.coordinator.uiState.value.playbackSessionToken

            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()
            assertEquals(ActivePlaybackModality.MEDIA3, h.coordinator.uiState.value.modality)
            assertEquals("new-m3", h.coordinator.currentItem()?.mediaId)

            // Evento atrasado da WebView antiga após troca de modalidade.
            oldAdapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = oldAdapter.loadedTracks.single(),
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()
            assertEquals("new-m3", h.coordinator.currentItem()?.mediaId)

            // Snapshot atrasado do Media3 pertencente a outro token.
            h.coordinator.updateMedia3Playback(
                mediaId = "new-m3",
                playbackState = Player.STATE_ENDED,
                isPlaying = false,
                playbackSessionToken = oldToken
            )
            assertEquals(PlaybackStatus.LOADING, h.coordinator.uiState.value.playbackStatus)
            assertEquals("new-m3", h.coordinator.currentItem()?.mediaId)

            // A última seleção da fila continua sendo a seleção efetiva.
            assertTrue(h.coordinator.playAt(0))
            advanceUntilIdle()
            assertTrue(h.coordinator.playAt(1))
            advanceUntilIdle()
            assertEquals("new-m3", h.coordinator.currentItem()?.mediaId)
            assertEquals(ActivePlaybackModality.MEDIA3, h.coordinator.uiState.value.modality)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun failuresAndUnavailabilityExposeErrorAndDoNotBlockNavigation() = runTest {
        val h = Harness(this)
        try {
            val m1 = media3Item("m1")
            val m2 = media3Item("m2")
            val y3 = youtubeItem("y3")

            h.media3.startResult = false
            assertFalse(h.coordinator.setQueue(listOf(m1, m2, y3), startIndex = 0))
            val failedState = h.coordinator.uiState.value
            assertEquals(PlaybackStatus.ERROR, failedState.playbackStatus)
            assertFalse(failedState.isPlaying)
            assertNotNull(failedState.errorMessage)
            assertEquals(ActivePlaybackModality.NONE, failedState.modality)

            h.media3.startResult = true
            assertTrue(h.coordinator.playAt(1))
            advanceUntilIdle()
            assertEquals("m2", h.coordinator.currentItem()?.mediaId)
            assertEquals(PlaybackStatus.LOADING, h.coordinator.uiState.value.playbackStatus)
            assertNull(h.coordinator.uiState.value.errorMessage)

            val token = h.coordinator.uiState.value.playbackSessionToken
            h.coordinator.updateMedia3Playback(
                mediaId = "m2",
                playbackState = Player.STATE_READY,
                isPlaying = false,
                errorCode = 2,
                positionMs = 0L,
                durationMs = 0L,
                playbackSessionToken = token
            )
            assertEquals(PlaybackStatus.ERROR, h.coordinator.uiState.value.playbackStatus)
            assertFalse(h.coordinator.uiState.value.isPlaying)

            assertTrue(h.coordinator.skipToNext())
            advanceUntilIdle()
            assertEquals("youtube:y3", h.coordinator.currentItem()?.mediaId)
            assertEquals(PlaybackStatus.LOADING, h.coordinator.uiState.value.playbackStatus)

            h.adapters.single().emitState(
                YouTubeEmbedPlaybackState(
                    track = y3.track,
                    status = YouTubeEmbedPlaybackStatus.UNAVAILABLE,
                    error = YouTubeEmbedPlaybackError(
                        YouTubeEmbedPlaybackErrorKind.VIDEO_UNAVAILABLE,
                        playerCode = 100
                    )
                )
            )
            advanceUntilIdle()
            assertEquals(PlaybackStatus.UNAVAILABLE, h.coordinator.uiState.value.playbackStatus)
            assertFalse(h.coordinator.uiState.value.isPlaying)
            assertNotNull(h.coordinator.uiState.value.errorMessage)
            assertEquals("youtube:y3", h.coordinator.currentItem()?.mediaId)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun unavailableCatalogSelectionPreservesGlobalQueue() = runTest {
        val h = Harness(
            scope = this,
            catalogCoordinator = CatalogPlaybackCoordinator(
                resolve = {
                    ApiResult.Success(
                        PlaybackResolutionResponse(
                            provider = "youtube",
                            externalId = it.externalId,
                            available = false,
                            modality = "UNAVAILABLE",
                            reason = "Faixa indisponível."
                        )
                    )
                }
            )
        )
        try {
            assertTrue(h.coordinator.setQueue(listOf(media3Item("existing"))))
            advanceUntilIdle()

            h.coordinator.selectCatalogTrack(
                YouTubeCatalogTrack(
                    provider = "youtube",
                    externalId = "blocked",
                    title = "Bloqueada",
                    artist = "",
                    album = "",
                    durationSeconds = 0,
                    artworkUrl = "",
                    streamUrl = ""
                )
            )
            advanceUntilIdle()

            assertEquals("Faixa indisponível.", h.unavailableReason)
            assertEquals(listOf("existing"), h.coordinator.queueItems().map { it.mediaId })
            assertEquals("existing", h.coordinator.currentItem()?.mediaId)
            assertEquals(ActivePlaybackModality.MEDIA3, h.coordinator.uiState.value.modality)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun media3EndEventAdvancesQueueOnceAndSkipsStaleDuplicates() = runTest {
        val h = Harness(this)
        try {
            assertTrue(
                h.coordinator.setQueue(
                    listOf(media3Item("m1"), youtubeItem("y2"), media3Item("m3"), media3Item("m4")),
                    startIndex = 0
                )
            )
            advanceUntilIdle()
            val token = h.coordinator.uiState.value.playbackSessionToken
            h.coordinator.updateMedia3Playback(
                mediaId = "m1",
                playbackState = Player.STATE_READY,
                isPlaying = true,
                playbackSessionToken = token
            )
            h.coordinator.updateMedia3Playback(
                mediaId = "m1",
                playbackState = Player.STATE_ENDED,
                isPlaying = false,
                playbackSessionToken = token
            )
            advanceUntilIdle()
            assertEquals("youtube:y2", h.coordinator.currentItem()?.mediaId)

            // Duplicata atrasada do mesmo término não deve avançar novamente.
            h.coordinator.updateMedia3Playback(
                mediaId = "m1",
                playbackState = Player.STATE_ENDED,
                isPlaying = false,
                playbackSessionToken = token
            )
            advanceUntilIdle()
            assertEquals("youtube:y2", h.coordinator.currentItem()?.mediaId)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun youtubeEndEventAdvancesQueueOnceAndReleasesBeforeNextMedia3() = runTest {
        val h = Harness(this)
        try {
            val y1 = youtubeItem("y1")
            assertTrue(
                h.coordinator.setQueue(
                    listOf(y1, media3Item("m2"), media3Item("m3")),
                    startIndex = 0
                )
            )
            advanceUntilIdle()
            val adapter = h.adapters.single()
            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = y1.track,
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()

            assertEquals("m2", h.coordinator.currentItem()?.mediaId)
            assertTrue(adapter.released)
            assertEquals("m2", h.media3.active?.mediaId)

            // Estado ENDED repetido do adaptador antigo é ignorado.
            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = y1.track,
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()
            assertEquals("m2", h.coordinator.currentItem()?.mediaId)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun youtubeNeverEntersMedia3TimelineAndNoTwoPlayersRunConcurrently() = runTest {
        val h = Harness(this)
        try {
            val items = listOf(
                media3Item("m1"),
                youtubeItem("y2"),
                youtubeItem("y3", videoId = "M7lc1UVf-VE"),
                media3Item("m4", modality = PlaybackModality.LICENSED_STREAM)
            )
            assertTrue(h.coordinator.setQueue(items, startIndex = 0))
            advanceUntilIdle()
            assertNoConcurrentPlayback(h)

            for (ignored in 1 until items.size) {
                assertTrue(h.coordinator.skipToNext())
                advanceUntilIdle()
                assertNoConcurrentPlayback(h)
            }

            assertTrue(h.media3.startedItems.isNotEmpty())
            assertTrue(
                h.media3.startedItems.all {
                    it.modality == PlaybackModality.LOCAL ||
                        it.modality == PlaybackModality.LICENSED_STREAM
                }
            )
            assertTrue(h.media3.startedItems.none { it.modality == PlaybackModality.YOUTUBE_EMBED })
            assertEquals(
                listOf("m1", "m4"),
                h.media3.startedItems.map { it.mediaId }
            )
            assertEquals(
                listOf("y2", "y3"),
                h.adapters.flatMap { adapter -> adapter.loadedTracks.map { it.externalId } }
            )
        } finally {
            h.coordinator.release()
        }
    }

    @Test
    fun staleEndedEventsForDuplicateContentDoNotAdvanceNewOccurrence() = runTest {
        val h = Harness(this)
        try {
            val first = youtubeItem("dup", occurrence = "a")
            val second = youtubeItem("dup", occurrence = "b")
            assertTrue(h.coordinator.setQueue(listOf(first, second), startIndex = 0))
            advanceUntilIdle()
            val adapter = h.adapters.single()
            assertEquals(PlaybackStatus.LOADING, h.coordinator.uiState.value.playbackStatus)

            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = first.track,
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()

            assertEquals("b", h.coordinator.currentItem()?.itemId)
            assertEquals(1, h.coordinator.uiState.value.currentIndex)
            assertEquals(PlaybackStatus.LOADING, h.coordinator.uiState.value.playbackStatus)
            assertEquals(
                listOf("dup", "dup"),
                adapter.loadedTracks.map { it.externalId }
            )

            // Um ENDED real da nova ocorrência continua sendo aceito.
            adapter.emitState(
                YouTubeEmbedPlaybackState(
                    track = second.track,
                    status = YouTubeEmbedPlaybackStatus.ENDED
                )
            )
            advanceUntilIdle()
            assertEquals("b", h.coordinator.currentItem()?.itemId)
            assertEquals(PlaybackStatus.ENDED, h.coordinator.uiState.value.playbackStatus)
            assertNoConcurrentPlayback(h)
        } finally {
            h.coordinator.release()
        }
    }

    private fun assertNoConcurrentPlayback(h: Harness) {
        val activeMedia3 = if (h.media3.active != null) 1 else 0
        val activeYouTube = h.adapters.count { it.activeTrack != null && !it.released }
        assertTrue(
            "Há reprodução concorrente: media3=$activeMedia3, youtube=$activeYouTube",
            activeMedia3 + activeYouTube <= 1
        )
    }

    private class Harness(
        scope: CoroutineScope,
        catalogCoordinator: CatalogPlaybackCoordinator = CatalogPlaybackCoordinator(
            resolve = { error("Catálogo não deve ser usado neste teste.") }
        )
    ) {
        val log = mutableListOf<String>()
        val adapters = mutableListOf<FakeYouTubeEmbedPlaybackAdapter>()
        val media3 = FakeMedia3(log)
        var unavailableReason: String? = null
        val failures = mutableListOf<CatalogPlaybackResult.FailureKind>()

        val coordinator = PlaybackSessionCoordinator(
            catalogCoordinator = catalogCoordinator,
            scope = scope,
            createYouTubeAdapter = {
                FakeYouTubeEmbedPlaybackAdapter(log).also { adapters += it }
            },
            enqueueAndPlayMedia3 = media3::start,
            stopMedia3 = media3::stop,
            onUnavailable = { unavailableReason = it },
            onFailure = { failures += it },
            playMedia3 = { media3.playCalls++ },
            pauseMedia3 = { media3.pauseCalls++ },
            seekMedia3 = {
                media3.seekCalls += it
                true
            }
        )
    }

    private class FakeMedia3(private val log: MutableList<String>) {
        var startResult = true
        var active: PlaybackMediaItem? = null
        var stopCalls = 0
        var playCalls = 0
        var pauseCalls = 0
        val seekCalls = mutableListOf<Long>()
        val startedItems = mutableListOf<PlaybackMediaItem>()

        fun start(item: PlaybackMediaItem): Boolean {
            if (!startResult) {
                log += "media3_fail:${item.mediaId}"
                return false
            }
            log += "media3_start:${item.mediaId}"
            startedItems += item
            active = item
            return true
        }

        fun stop() {
            log += "media3_stop"
            stopCalls++
            active = null
        }
    }

    private class FakeYouTubeEmbedPlaybackAdapter(
        private val log: MutableList<String>
    ) : YouTubeEmbedPlaybackAdapter {
        private val mutableState = MutableStateFlow(YouTubeEmbedPlaybackState())
        override val state: StateFlow<YouTubeEmbedPlaybackState> = mutableState
        val loadedTracks = mutableListOf<YouTubeEmbedTrack>()
        var released = false
        var releaseCalls = 0
        var activeTrack: YouTubeEmbedTrack? = null
        var playCalls = 0
        var pauseCalls = 0
        val seekCalls = mutableListOf<Long>()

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

        override suspend fun play() {
            playCalls++
        }

        override suspend fun pause() {
            pauseCalls++
        }

        override suspend fun seekTo(positionMs: Long) {
            seekCalls += positionMs
        }

        override fun release() {
            releaseCalls++
            released = true
            activeTrack = null
            log += "yt_release"
            mutableState.value = YouTubeEmbedPlaybackState()
        }

        fun emitState(state: YouTubeEmbedPlaybackState) {
            mutableState.value = state
        }
    }

    private fun media3Item(
        mediaId: String,
        modality: PlaybackModality = PlaybackModality.LOCAL,
        occurrence: String = mediaId
    ) = PlaybackQueueItem.Media3(
        media = PlaybackMediaItem(
            mediaId = mediaId,
            modality = modality,
            sourceUri = if (modality == PlaybackModality.LOCAL) {
                "android.resource://com.paulolevill.listen.mobile/1"
            } else {
                "https://audio.example/$mediaId.m4a"
            },
            title = "Título $mediaId",
            artist = "Artista",
            artworkUri = "https://image.example/$mediaId.jpg",
            durationMs = 120_000L
        ),
        itemId = occurrence
    )

    private fun youtubeItem(
        externalId: String,
        videoId: String = "dQw4w9WgXcQ",
        occurrence: String = externalId
    ) = PlaybackQueueItem.YouTube(
        track = YouTubeEmbedTrack(
            videoId = videoId,
            provider = "youtube",
            externalId = externalId,
            title = "Título $externalId",
            artist = "Artista",
            album = "Álbum",
            artworkUrl = "https://image.example/$externalId.jpg",
            durationMs = 90_000L
        ),
        itemId = occurrence
    )
}
