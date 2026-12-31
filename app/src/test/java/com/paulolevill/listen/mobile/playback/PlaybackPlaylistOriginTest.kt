package com.paulolevill.listen.mobile.playback

import com.paulolevill.listen.mobile.data.remote.HomeApi
import com.paulolevill.listen.mobile.data.remote.dto.AlbumLikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.LikeToggleResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlayedPlaylistResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendationsResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecordListeningEventRequest
import com.paulolevill.listen.mobile.data.remote.dto.SearchQueryLogRequest
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackPlaylistOriginTest {

    private class FakeHomeApi(
        private val failPlaylistPlay: Boolean = false
    ) : HomeApi {
        val recordedPlaylistIds = mutableListOf<String>()
        val recordedHistoryTracks = mutableListOf<YouTubeCatalogTrack>()
        val recordedEvents = mutableListOf<RecordListeningEventRequest>()

        override suspend fun getHomeRecommendations(): RecommendationsResponse = error("unused")
        override suspend fun getLikedTracks(): List<YouTubeCatalogTrack> = error("unused")
        override suspend fun getListeningHistory(): List<YouTubeCatalogTrack> = error("unused")
        override suspend fun recordListeningEvent(request: RecordListeningEventRequest) {
            recordedEvents.add(request)
        }
        override suspend fun recordRecommendationExposures(
            request: com.paulolevill.listen.mobile.data.remote.dto.RecordRecommendationExposuresRequest,
            authorization: String?
        ): retrofit2.Response<Unit> = retrofit2.Response.success(204, Unit)
        override suspend fun recordListeningHistory(track: YouTubeCatalogTrack) {
            recordedHistoryTracks.add(track)
        }
        override suspend fun getPlayedPlaylists(): List<PlayedPlaylistResponse> = emptyList()
        override suspend fun recordPlaylistPlay(playlistId: String) {
            if (failPlaylistPlay) throw RuntimeException("network error")
            recordedPlaylistIds.add(playlistId)
        }
        override suspend fun toggleLike(track: YouTubeCatalogTrack): LikeToggleResponse = error("unused")
        override suspend fun getLikedAlbums(): List<RecommendedAlbumResponse> = error("unused")
        override suspend fun toggleLikedAlbum(album: RecommendedAlbumResponse): AlbumLikeToggleResponse = error("unused")
        override suspend fun recordSearch(request: SearchQueryLogRequest) = error("unused")
    }

    private fun ytItem(
        id: String = "dQw4w9WgXcQ",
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
        sourcePlaylistId = sourcePlaylistId
    )

    @Test
    fun reportsPlaylistPlayOnlyAfterValidListeningWithOrigin() = runTest {
        val api = FakeHomeApi()
        val reporter = PlaybackEventReporter(api = api, scope = TestScope(StandardTestDispatcher(testScheduler)))

        val item = ytItem(sourcePlaylistId = "pl-123")
        // Short listen (<30s and <50%) should NOT record anything.
        reporter.reportEnded(item, positionMs = 5_000L, completed = false, sessionToken = 1L)
        advanceUntilIdle()
        assertTrue(api.recordedPlaylistIds.isEmpty())
        assertTrue(api.recordedHistoryTracks.isEmpty())

        // Valid listen (>=30s) SHOULD record event, history and playlist play.
        reporter.reportEnded(item, positionMs = 35_000L, completed = false, sessionToken = 2L)
        advanceUntilIdle()
        assertEquals(listOf("pl-123"), api.recordedPlaylistIds)
        assertEquals(1, api.recordedHistoryTracks.size)
        assertEquals(1, api.recordedEvents.size)
    }

    @Test
    fun doesNotReportPlaylistPlayWhenItemHasNoSourcePlaylistId() = runTest {
        val api = FakeHomeApi()
        val reporter = PlaybackEventReporter(api = api, scope = TestScope(StandardTestDispatcher(testScheduler)))

        reporter.reportEnded(ytItem(sourcePlaylistId = null), positionMs = 40_000L, completed = false, sessionToken = 1L)
        advanceUntilIdle()

        assertTrue(api.recordedPlaylistIds.isEmpty())
        assertEquals(1, api.recordedHistoryTracks.size)
    }

    @Test
    fun mixedQueuePreservesPerItemSourcePlaylistId() {
        val queue = PlaybackQueue()
        val fromPlaylistA = ytItem(id = "dQw4w9WgXcQ", sourcePlaylistId = "pl-a")
        val fromSearch = ytItem(id = "9bZkp7q19f0", sourcePlaylistId = null)
        val fromPlaylistB = ytItem(id = "3JZ_D3ELwOQ", sourcePlaylistId = "pl-b")

        assertTrue(queue.replace(listOf(fromPlaylistA, fromSearch, fromPlaylistB), 0))
        assertEquals("pl-a", queue.items[0].sourcePlaylistId)
        assertNull(queue.items[1].sourcePlaylistId)
        assertEquals("pl-b", queue.items[2].sourcePlaylistId)
    }

    @Test
    fun replacingQueueClearsPreviousSourcePlaylistId() {
        val queue = PlaybackQueue()
        val fromPlaylist = ytItem(id = "dQw4w9WgXcQ", sourcePlaylistId = "pl-old")
        val fromHome = ytItem(id = "9bZkp7q19f0", sourcePlaylistId = null)

        assertTrue(queue.replace(listOf(fromPlaylist), 0))
        assertEquals("pl-old", queue.currentItem?.sourcePlaylistId)

        assertTrue(queue.replace(listOf(fromHome), 0))
        assertNull(queue.currentItem?.sourcePlaylistId)
    }

    @Test
    fun duplicateTrackOccurrencesKeepTheirOwnSourcePlaylistId() {
        val queue = PlaybackQueue()
        val fromPlaylist = ytItem(id = "dQw4w9WgXcQ", sourcePlaylistId = "pl-1")
        val fromSearch = ytItem(id = "dQw4w9WgXcQ", sourcePlaylistId = null)

        assertTrue(queue.replace(listOf(fromPlaylist, fromSearch), 0))
        assertEquals("pl-1", queue.items[0].sourcePlaylistId)
        assertNull(queue.items[1].sourcePlaylistId)
    }

    @Test
    fun playlistPlayFailureDoesNotBlockEventOrHistoryReporting() = runTest {
        val api = FakeHomeApi(failPlaylistPlay = true)
        val reporter = PlaybackEventReporter(api = api, scope = TestScope(StandardTestDispatcher(testScheduler)))

        reporter.reportEnded(ytItem(sourcePlaylistId = "pl-fail"), positionMs = 45_000L, completed = false, sessionToken = 1L)
        advanceUntilIdle()

        assertEquals(1, api.recordedEvents.size)
        assertEquals(1, api.recordedHistoryTracks.size)
        assertTrue(api.recordedPlaylistIds.isEmpty())
    }
}
