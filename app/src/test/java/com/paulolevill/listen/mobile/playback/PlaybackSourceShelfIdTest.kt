package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.TrackRecommendationsSource
import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolutionResponse
import com.paulolevill.listen.mobile.data.remote.dto.TrackRadioResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.home.buildShelfPlaybackContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackSourceShelfIdTest {

    // 1. Daily Mix propaga "daily-mix" tanto para YouTube quanto para Media3.
    @Test
    fun dailyMixContextPropagatesSourceShelfId() = runTest {
        val h = Harness(this)
        try {
            h.modalities["9bZkp7q19f0"] = "LICENSED STREAM"
            val tracks = listOf(
                catalogTrack("dQw4w9WgXcQ"),
                catalogTrack("9bZkp7q19f0")
            )
            h.coordinator.selectCatalogContext(
                tracks = tracks,
                startIndex = 0,
                context = PlaybackQueueContext(
                    type = PlaybackQueueContextType.MIX,
                    id = RECOMMENDATION_SHELF_ID_DAILY_MIX
                )
            )
            advanceUntilIdle()

            val items = h.coordinator.queueItems()
            assertEquals(2, items.size)
            assertTrue(items[0] is PlaybackQueueItem.YouTube)
            assertTrue(items[1] is PlaybackQueueItem.Media3)
            assertEquals("daily-mix", items[0].sourceShelfId)
            assertEquals("daily-mix", items[1].sourceShelfId)
        } finally {
            h.coordinator.release()
        }
    }

    // 2. Radar propaga "discovery-weekly" (com normalização).
    @Test
    fun discoveryRadarContextPropagatesSourceShelfId() = runTest {
        val h = Harness(this)
        try {
            h.modalities["3JZ_D3ELwOQ"] = "LICENSED STREAM"
            val tracks = listOf(
                catalogTrack("dQw4w9WgXcQ"),
                catalogTrack("3JZ_D3ELwOQ")
            )
            h.coordinator.selectCatalogContext(
                tracks = tracks,
                startIndex = 0,
                context = PlaybackQueueContext(
                    type = PlaybackQueueContextType.DISCOVERY_RADAR,
                    id = "  DISCOVERY-WEEKLY  "
                )
            )
            advanceUntilIdle()

            val items = h.coordinator.queueItems()
            assertEquals(2, items.size)
            assertTrue(items[0] is PlaybackQueueItem.YouTube)
            assertTrue(items[1] is PlaybackQueueItem.Media3)
            assertEquals("discovery-weekly", items[0].sourceShelfId)
            assertEquals("discovery-weekly", items[1].sourceShelfId)
        } finally {
            h.coordinator.release()
        }
    }

    // 3. ID de shelf desconhecido ou incompatível não propaga origem.
    @Test
    fun unknownOrIncompatibleShelfIdDoesNotPropagateSourceShelfId() = runTest {
        val h = Harness(this)
        try {
            val track = catalogTrack("dQw4w9WgXcQ")

            h.coordinator.selectCatalogContext(
                tracks = listOf(track),
                startIndex = 0,
                context = PlaybackQueueContext(PlaybackQueueContextType.MIX, id = "other-shelf")
            )
            advanceUntilIdle()
            assertNull(h.coordinator.queueItems().single().sourceShelfId)

            // Tipo e ID incompatíveis.
            h.coordinator.selectCatalogContext(
                tracks = listOf(track),
                startIndex = 0,
                context = PlaybackQueueContext(
                    type = PlaybackQueueContextType.MIX,
                    id = RECOMMENDATION_SHELF_ID_DISCOVERY_RADAR
                )
            )
            advanceUntilIdle()
            assertNull(h.coordinator.queueItems().single().sourceShelfId)

            h.coordinator.selectCatalogContext(
                tracks = listOf(track),
                startIndex = 0,
                context = PlaybackQueueContext(
                    type = PlaybackQueueContextType.DISCOVERY_RADAR,
                    id = RECOMMENDATION_SHELF_ID_DAILY_MIX
                )
            )
            advanceUntilIdle()
            assertNull(h.coordinator.queueItems().single().sourceShelfId)
        } finally {
            h.coordinator.release()
        }
    }

    // 4. Playlist não propaga sourceShelfId (e preserva sourcePlaylistId).
    @Test
    fun playlistContextDoesNotPropagateSourceShelfId() = runTest {
        val h = Harness(this)
        try {
            h.coordinator.selectCatalogContext(
                tracks = listOf(catalogTrack("dQw4w9WgXcQ")),
                startIndex = 0,
                context = PlaybackQueueContext(PlaybackQueueContextType.PLAYLIST, id = "pl-1"),
                sourcePlaylistId = "pl-1"
            )
            advanceUntilIdle()

            val item = h.coordinator.queueItems().single()
            assertEquals("pl-1", item.sourcePlaylistId)
            assertNull(item.sourceShelfId)

            assertNull(
                resolveSourceShelfId(
                    PlaybackQueueContext(PlaybackQueueContextType.PLAYLIST, id = RECOMMENDATION_SHELF_ID_DAILY_MIX)
                )
            )
        } finally {
            h.coordinator.release()
        }
    }

    // 5. Álbum não propaga sourceShelfId.
    @Test
    fun albumContextDoesNotPropagateSourceShelfId() = runTest {
        val h = Harness(this)
        try {
            h.coordinator.selectCatalogAlbum(
                tracks = listOf(catalogTrack("dQw4w9WgXcQ"), catalogTrack("9bZkp7q19f0")),
                startIndex = 0
            )
            advanceUntilIdle()

            h.coordinator.queueItems().forEach { item ->
                assertNull(item.sourceShelfId)
            }
            assertNull(
                resolveSourceShelfId(
                    PlaybackQueueContext(PlaybackQueueContextType.ALBUM, id = RECOMMENDATION_SHELF_ID_DAILY_MIX)
                )
            )
        } finally {
            h.coordinator.release()
        }
    }

    // 6. Pesquisa / TRACK_RADIO e selectCatalogTrack não propagam origem.
    @Test
    fun searchTrackRadioAndSelectCatalogTrackDoNotPropagateSourceShelfId() = runTest {
        val h = Harness(this)
        try {
            h.radioRecommendations = listOf(catalogTrack("kJQP7kiw5Fk"))

            h.coordinator.selectTrackWithRadio(catalogTrack("dQw4w9WgXcQ"))
            advanceUntilIdle()

            val radioItems = h.coordinator.queueItems()
            assertEquals(2, radioItems.size)
            assertEquals(PlaybackQueueContextType.TRACK_RADIO, h.coordinator.uiState.value.queueContext.type)
            radioItems.forEach { assertNull(it.sourceShelfId) }

            h.coordinator.selectCatalogTrack(catalogTrack("9bZkp7q19f0"))
            advanceUntilIdle()
            assertNull(h.coordinator.queueItems().single().sourceShelfId)

            assertNull(
                resolveSourceShelfId(
                    PlaybackQueueContext(PlaybackQueueContextType.MANUAL, id = RECOMMENDATION_SHELF_ID_DAILY_MIX)
                )
            )
            assertNull(
                resolveSourceShelfId(
                    PlaybackQueueContext(PlaybackQueueContextType.TRACK_RADIO, id = RECOMMENDATION_SHELF_ID_DISCOVERY_RADAR)
                )
            )
        } finally {
            h.coordinator.release()
        }
    }

    // 7. Adição manual à fila não herda origem do shelf ativo.
    @Test
    fun manualEnqueueDoesNotInheritActiveShelfOrigin() = runTest {
        val h = Harness(this)
        try {
            h.coordinator.selectCatalogContext(
                tracks = listOf(catalogTrack("dQw4w9WgXcQ")),
                startIndex = 0,
                context = PlaybackQueueContext(
                    type = PlaybackQueueContextType.MIX,
                    id = RECOMMENDATION_SHELF_ID_DAILY_MIX
                )
            )
            advanceUntilIdle()

            h.coordinator.enqueueTrack(catalogTrack("9bZkp7q19f0"))
            advanceUntilIdle()

            val items = h.coordinator.queueItems()
            assertEquals(2, items.size)
            assertEquals("daily-mix", items[0].sourceShelfId)
            assertNull(items[1].sourceShelfId)
        } finally {
            h.coordinator.release()
        }
    }

    // 8. Cópia, duplicatas e reordenação preservam sourceShelfId.
    @Test
    fun copyDuplicatesAndMovePreserveSourceShelfId() {
        val queue = PlaybackQueue()
        val ytA = ytItem("dQw4w9WgXcQ", sourceShelfId = "daily-mix")
        val ytDuplicate = ytItem("dQw4w9WgXcQ", sourceShelfId = "discovery-weekly")
        val mediaB = media3Item("track-b", sourceShelfId = "daily-mix")

        assertEquals("daily-mix", ytA.copy(itemId = "custom-id").sourceShelfId)
        assertEquals("daily-mix", mediaB.copy(itemId = "custom-media-id").sourceShelfId)

        assertTrue(queue.replace(listOf(ytA, mediaB, ytDuplicate), startIndex = 0))
        assertEquals("daily-mix", queue.items[0].sourceShelfId)
        assertEquals("daily-mix", queue.items[1].sourceShelfId)
        assertEquals("discovery-weekly", queue.items[2].sourceShelfId)
        assertEquals("youtube:dQw4w9WgXcQ#2", queue.items[2].itemId)

        assertTrue(queue.move(fromIndex = 2, toIndex = 0))
        assertEquals("discovery-weekly", queue.items[0].sourceShelfId)
        assertEquals("daily-mix", queue.items[1].sourceShelfId)
        assertEquals("daily-mix", queue.items[2].sourceShelfId)
    }

    // 9. YouTube e Media3 mantêm comportamento equivalente para sourceShelfId.
    @Test
    fun youtubeAndMedia3PreserveSourceShelfIdEquivalently() {
        val yt = ytItem("dQw4w9WgXcQ", sourcePlaylistId = "pl-1", sourceShelfId = "daily-mix")
        val media = media3Item("track-1", sourcePlaylistId = "pl-1", sourceShelfId = "daily-mix")

        assertEquals(yt.sourceShelfId, media.sourceShelfId)
        assertEquals(yt.sourcePlaylistId, media.sourcePlaylistId)
        assertEquals("daily-mix", yt.sourceShelfId)
        assertEquals("daily-mix", media.sourceShelfId)
    }

    // 10. RECOMMENDED e ALL constroem o mesmo contexto a partir de shelf.id, sem depender do título.
    @Test
    fun shelfPlaybackContextBuilderMatchesIdIndependentlyOfVisualTitle() {
        val mixContext = buildShelfPlaybackContext(RECOMMENDATION_SHELF_ID_DAILY_MIX)
        val radarContext = buildShelfPlaybackContext("  DISCOVERY-WEEKLY  ")
        val titleInsteadOfId = buildShelfPlaybackContext("Mixes de músicas")

        assertEquals(
            PlaybackQueueContext(PlaybackQueueContextType.MIX, id = RECOMMENDATION_SHELF_ID_DAILY_MIX),
            mixContext
        )
        assertEquals("daily-mix", resolveSourceShelfId(mixContext!!))

        assertEquals(
            PlaybackQueueContext(PlaybackQueueContextType.DISCOVERY_RADAR, id = "  DISCOVERY-WEEKLY  "),
            radarContext
        )
        assertEquals("discovery-weekly", resolveSourceShelfId(radarContext!!))

        assertNull(titleInsteadOfId)
    }

    private fun ytItem(
        id: String,
        sourcePlaylistId: String? = null,
        sourceShelfId: String? = null
    ) = PlaybackQueueItem.YouTube(
        track = YouTubeEmbedTrack(
            provider = "youtube",
            externalId = id,
            videoId = id,
            title = "Song $id",
            artist = "Artist",
            album = "",
            artworkUrl = "",
            durationMs = 180_000L
        ),
        sourcePlaylistId = sourcePlaylistId,
        sourceShelfId = sourceShelfId
    )

    private fun media3Item(
        externalId: String,
        sourcePlaylistId: String? = null,
        sourceShelfId: String? = null
    ) = PlaybackQueueItem.Media3(
        media = PlaybackMediaItem(
            mediaId = "youtube:$externalId",
            modality = PlaybackModality.LICENSED_STREAM,
            sourceUri = "https://cdn.example.com/$externalId.m4a",
            title = "Song $externalId",
            artist = "Artist",
            album = "",
            artworkUri = null,
            durationMs = 180_000L
        ),
        sourcePlaylistId = sourcePlaylistId,
        sourceShelfId = sourceShelfId
    )

    private fun catalogTrack(externalId: String) = YouTubeCatalogTrack(
        provider = "youtube",
        externalId = externalId,
        title = "Song $externalId",
        artist = "Artist",
        album = "Album",
        durationSeconds = 180,
        artworkUrl = "https://img.example.com/$externalId.jpg",
        streamUrl = ""
    )

    private class Harness(scope: CoroutineScope) {
        val modalities = mutableMapOf<String, String>()
        var radioRecommendations: List<YouTubeCatalogTrack> = emptyList()

        private val catalog = CatalogPlaybackCoordinator(
            resolve = { request ->
                val modality = modalities[request.externalId] ?: "YOUTUBE EMBED"
                ApiResult.Success(
                    if (modality == "LICENSED STREAM") {
                        PlaybackResolutionResponse(
                            provider = request.provider,
                            externalId = request.externalId,
                            available = true,
                            modality = "LICENSED STREAM",
                            streamUrl = "https://cdn.example.com/${request.externalId}.m4a"
                        )
                    } else {
                        PlaybackResolutionResponse(
                            provider = request.provider,
                            externalId = request.externalId,
                            available = true,
                            modality = "YOUTUBE EMBED",
                            embedVideoId = request.externalId
                        )
                    }
                )
            }
        )

        private val fakeRecommendations = object : TrackRecommendationsSource {
            override suspend fun getTrackRecommendations(
                provider: String,
                externalId: String,
                limit: Int,
                exclude: List<String>,
                sessionId: String?
            ): ApiResult<TrackRadioResponse> = ApiResult.Success(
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
                    recommendations = radioRecommendations,
                    count = radioRecommendations.size,
                    hasMore = false,
                    source = "listenbrainz-lb-radio",
                    reason = "",
                    sessionId = sessionId ?: "11111111-1111-4111-8111-111111111111",
                    hasCandidatesToProcess = false,
                    temporarilyUnavailable = false
                )
            )
        }

        val coordinator = PlaybackSessionCoordinator(
            catalogCoordinator = catalog,
            scope = scope,
            createYouTubeAdapter = { FakeYouTubeAdapter() },
            enqueueAndPlayMedia3 = { true },
            stopMedia3 = {},
            recommendationsSource = fakeRecommendations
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
}
