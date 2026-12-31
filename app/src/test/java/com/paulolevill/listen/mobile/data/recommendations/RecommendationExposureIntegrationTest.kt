package com.paulolevill.listen.mobile.data.recommendations

import com.paulolevill.listen.mobile.data.remote.HomeApi
import com.paulolevill.listen.mobile.data.remote.dto.AlbumLikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.LikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlayedPlaylistResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecordListeningEventRequest
import com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest
import com.paulolevill.listen.mobile.data.remote.dto.SearchQueryLogRequest
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.playback.PlaybackEventReporter
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

@OptIn(ExperimentalCoroutinesApi::class)
class RecommendationExposureIntegrationTest {

    private class InMemoryStore : RecommendationExposureKeyValueStore {
        private val map = ConcurrentHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private class StubHomeApi : HomeApi {
        val historyCalls = mutableListOf<YouTubeCatalogTrack>()
        val eventCalls = mutableListOf<RecordListeningEventRequest>()
        val playlistPlayCalls = mutableListOf<String>()

        override suspend fun getHomeRecommendations() = RecommendationsResponse()
        override suspend fun getLikedTracks(): List<YouTubeCatalogTrack> = emptyList()
        override suspend fun getListeningHistory(): List<YouTubeCatalogTrack> = emptyList()
        override suspend fun recordListeningEvent(request: RecordListeningEventRequest) {
            eventCalls.add(request)
        }
        override suspend fun recordRecommendationExposures(
            request: RecordRecommendationExposuresRequest,
            authorization: String?
        ): Response<Unit> = Response.success(204, Unit)
        override suspend fun recordListeningHistory(track: YouTubeCatalogTrack) {
            historyCalls.add(track)
        }
        override suspend fun getPlayedPlaylists(): List<PlayedPlaylistResponse> = emptyList()
        override suspend fun recordPlaylistPlay(playlistId: String) {
            playlistPlayCalls.add(playlistId)
        }
        override suspend fun toggleLike(track: YouTubeCatalogTrack): LikeToggleResponse = error("unused")
        override suspend fun getLikedAlbums(): List<RecommendedAlbumResponse> = emptyList()
        override suspend fun toggleLikedAlbum(album: RecommendedAlbumResponse): AlbumLikeToggleResponse = error("unused")
        override suspend fun recordSearch(request: SearchQueryLogRequest) = Unit
    }

    private fun ytItem(
        id: String = "dQw4w9WgXcQ",
        sourceShelfId: String? = null,
        sourcePlaylistId: String? = null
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

    // --- SHOWN: viewport intersection ---

    @Test
    fun fullyVisibleTrackIntersectsViewport() {
        assertTrue(
            hasMeaningfulViewportIntersection(
                itemLeft = 16f, itemTop = 100f, itemRight = 340f, itemBottom = 160f,
                viewportLeft = 0f, viewportTop = 0f, viewportRight = 400f, viewportBottom = 800f
            )
        )
    }

    @Test
    fun trackBelowFoldOrHorizontallyOutsideViewportDoesNotIntersect() {
        // Below vertical fold
        assertFalse(
            hasMeaningfulViewportIntersection(
                itemLeft = 16f, itemTop = 850f, itemRight = 340f, itemBottom = 910f,
                viewportLeft = 0f, viewportTop = 0f, viewportRight = 400f, viewportBottom = 800f
            )
        )
        // Horizontally outside LazyRow viewport
        assertFalse(
            hasMeaningfulViewportIntersection(
                itemLeft = 420f, itemTop = 100f, itemRight = 740f, itemBottom = 160f,
                viewportLeft = 0f, viewportTop = 0f, viewportRight = 400f, viewportBottom = 800f
            )
        )
        // Barely peeking vertically (10% < 25%)
        assertFalse(
            hasMeaningfulViewportIntersection(
                itemLeft = 16f, itemTop = 794f, itemRight = 340f, itemBottom = 854f,
                viewportLeft = 0f, viewportTop = 0f, viewportRight = 400f, viewportBottom = 800f
            )
        )
    }

    // --- SHOWN: deduplication, sessions, user isolation ---

    @Test
    fun shownDeduplicatesWithinSessionAndAllowsNewLegitimateSession() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        val sent = mutableListOf<RecordRecommendationExposuresRequest>()
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { req ->
                sent.add(req)
                Response.success(204, Unit)
            },
            currentUserIdProvider = { "user-1" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-1"))
        // Recomposição / scroll / reentrada na mesma sessão não duplica.
        assertFalse(tracker.recordShown("daily-mix", "youtube", "vid-1"))
        // Shelf desconhecida não gera evento.
        assertFalse(tracker.recordShown("other-shelf", "youtube", "vid-1"))

        val firstPersisted = tracker.persistBufferedEvents()
        assertEquals(1, firstPersisted.size)
        assertEquals(1, firstPersisted.single().items.size)

        // Nova sessão legítima permite novo shown.
        tracker.startNewExposureSession("user-1")
        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-1"))
        val secondPersisted = tracker.persistBufferedEvents()
        assertEquals(1, secondPersisted.size)
        assertEquals(1, secondPersisted.single().items.size)

        tracker.flushPending()
        assertEquals(2, sent.size)
    }

    @Test
    fun userSwitchIsolatesShownDeduplicationAndPreservesPreviousPersistedBatches() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        var activeUser = "user-a"
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { Response.success(204, Unit) },
            currentUserIdProvider = { activeUser },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-1"))
        tracker.persistBufferedEvents()
        assertEquals(1, store.loadPending("user-a").size)

        // Outro usuário pode registrar shown da mesma faixa sem interferência.
        activeUser = "user-b"
        assertTrue(tracker.recordShown("daily-mix", "youtube", "vid-1"))
        tracker.persistBufferedEvents()

        assertEquals(1, store.loadPending("user-a").size)
        assertEquals(1, store.loadPending("user-b").size)
    }

    // --- CLICKED ---

    @Test
    fun clickedRecordsOnlyAllowedShelvesAndGroupsByShelf() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { Response.success(204, Unit) },
            currentUserIdProvider = { "user-1" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )

        assertTrue(tracker.recordClicked("daily-mix", "youtube", "dQw4w9WgXcQ"))
        assertTrue(tracker.recordClicked("discovery-weekly", "youtube", "9bZkp7q19f0"))
        assertFalse(tracker.recordClicked("unknown", "youtube", "3JZ_D3ELwOQ"))

        val batches = tracker.persistBufferedEvents()
        assertEquals(2, batches.size)
        assertEquals(setOf("daily-mix", "discovery-weekly"), batches.map { it.shelfId }.toSet())
        assertTrue(batches.all { it.items.single().eventType == "clicked" })
    }

    // --- PLAYED via PlaybackEventReporter ---

    @Test
    fun playedReportedOnlyForValidListeningWithSourceShelfId() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        val sent = mutableListOf<RecordRecommendationExposuresRequest>()
        val api = StubHomeApi()
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { req ->
                sent.add(req)
                Response.success(204, Unit)
            },
            currentUserIdProvider = { "user-1" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )
        val reporter = PlaybackEventReporter(
            api = api,
            scope = TestScope(StandardTestDispatcher(testScheduler)),
            exposureTracker = tracker
        )

        val mixItem = ytItem(id = "dQw4w9WgXcQ", sourceShelfId = "daily-mix")
        val radarItem = ytItem(id = "9bZkp7q19f0", sourceShelfId = "discovery-weekly")
        val playlistItem = ytItem(id = "3JZ_D3ELwOQ", sourceShelfId = null, sourcePlaylistId = "pl-1")
        val manualItem = ytItem(id = "kJQP7kiw5Fk", sourceShelfId = null)

        // Escuta curta/inválida NÃO gera played.
        reporter.reportEnded(mixItem, positionMs = 5_000L, completed = false, sessionToken = 1L)
        // Escutas válidas de shelf geram played com sua própria origem.
        reporter.reportEnded(mixItem, positionMs = 35_000L, completed = false, sessionToken = 2L)
        reporter.reportEnded(radarItem, positionMs = 180_000L, completed = true, sessionToken = 3L)
        // Mesma sessão repetida NÃO duplica.
        reporter.reportEnded(mixItem, positionMs = 35_000L, completed = false, sessionToken = 2L)
        // Playlist e manual NÃO geram played de exposição.
        reporter.reportEnded(playlistItem, positionMs = 60_000L, completed = false, sessionToken = 4L)
        reporter.reportEnded(manualItem, positionMs = 60_000L, completed = false, sessionToken = 5L)
        advanceUntilIdle()
        // Garante flush de qualquer evento persistido enquanto um flush anterior estava em andamento.
        tracker.flushPending()

        assertEquals(2, sent.size)
        val recordedByShelf = sent.associateBy { it.shelfId }
        assertEquals("played", recordedByShelf["daily-mix"]!!.items.single().eventType)
        assertEquals("dQw4w9WgXcQ", recordedByShelf["daily-mix"]!!.items.single().externalId)
        assertEquals("played", recordedByShelf["discovery-weekly"]!!.items.single().eventType)
        assertEquals("9bZkp7q19f0", recordedByShelf["discovery-weekly"]!!.items.single().externalId)

        // Histórico normal e playlist continuam funcionando normalmente.
        assertEquals(4, api.historyCalls.size)
        assertEquals(listOf("pl-1"), api.playlistPlayCalls)
    }

    @Test
    fun networkFailureDuringPlayedDoesNotBlockHistoryOrPlayback() = runTest {
        val store = RecommendationExposureStore(InMemoryStore())
        val api = StubHomeApi()
        val tracker = RecommendationExposureTracker(
            store = store,
            sendRequest = { throw IOException("offline") },
            currentUserIdProvider = { "user-1" },
            ioDispatcher = StandardTestDispatcher(testScheduler)
        )
        val reporter = PlaybackEventReporter(
            api = api,
            scope = TestScope(StandardTestDispatcher(testScheduler)),
            exposureTracker = tracker
        )

        reporter.reportEnded(ytItem(sourceShelfId = "daily-mix"), positionMs = 45_000L, completed = false, sessionToken = 1L)
        advanceUntilIdle()

        // Histórico e evento de escuta foram gravados normalmente.
        assertEquals(1, api.historyCalls.size)
        assertEquals(1, api.eventCalls.size)
        // Lote de exposição ficou preservado para retry.
        val pending = store.loadPending("user-1")
        assertEquals(1, pending.size)
        assertEquals("played", pending.single().items.single().eventType)
    }
}
