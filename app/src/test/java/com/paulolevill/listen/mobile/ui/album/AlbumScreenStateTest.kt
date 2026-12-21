package com.paulolevill.listen.mobile.ui.album

import com.paulolevill.listen.mobile.data.remote.AlbumUiState
import com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumScreenStateTest {

    @Test
    fun formatTrackDuration_formatsMinutesAndSeconds() {
        assertEquals("0:59", formatTrackDuration(59))
        assertEquals("1:00", formatTrackDuration(60))
        assertEquals("1:05", formatTrackDuration(65))
        assertEquals("3:20", formatTrackDuration(200))
        assertEquals("10:03", formatTrackDuration(603))
        assertEquals("59:59", formatTrackDuration(3599))
    }

    @Test
    fun formatTrackDuration_returnsPlaceholderForNonPositive() {
        assertEquals("--:--", formatTrackDuration(0))
        assertEquals("--:--", formatTrackDuration(-10))
    }

    @Test
    fun albumTracklistSource_returnsSourceWhenValid() {
        val source = albumTracklistSource(album(sourceProvider = "deezer", sourceAlbumId = "103248"))

        assertEquals("deezer" to "103248", source)
    }

    @Test
    fun albumTracklistSource_trimsSourceValues() {
        val source = albumTracklistSource(
            album(sourceProvider = " youtube-playlist ", sourceAlbumId = " PL123456789 ")
        )

        assertEquals("youtube-playlist" to "PL123456789", source)
    }

    @Test
    fun albumTracklistSource_returnsNullWhenProviderMissing() {
        assertNull(albumTracklistSource(album(sourceProvider = null, sourceAlbumId = "103248")))
        assertNull(albumTracklistSource(album(sourceProvider = "", sourceAlbumId = "103248")))
        assertNull(albumTracklistSource(album(sourceProvider = "   ", sourceAlbumId = "103248")))
    }

    @Test
    fun albumTracklistSource_returnsNullWhenAlbumIdMissing() {
        assertNull(albumTracklistSource(album(sourceProvider = "deezer", sourceAlbumId = null)))
        assertNull(albumTracklistSource(album(sourceProvider = "deezer", sourceAlbumId = "")))
        assertNull(albumTracklistSource(album(sourceProvider = "deezer", sourceAlbumId = "   ")))
    }

    @Test
    fun loadedStatePreservesTracklistAndStatus() {
        val tracklist = AlbumTracklistResponse(
            status = "partial",
            expectedTracks = 3,
            tracks = listOf(track("t1"), track("t2"))
        )
        val state: AlbumUiState = AlbumUiState.Loaded(tracklist)

        assertTrue(state is AlbumUiState.Loaded)
        val loaded = state as AlbumUiState.Loaded
        assertEquals("partial", loaded.tracklist.status)
        assertEquals(3, loaded.tracklist.expectedTracks)
        assertEquals(2, loaded.tracklist.tracks.size)
        assertEquals("t1", loaded.tracklist.tracks.first().externalId)
    }

    @Test
    fun emptyErrorAndLoadingAreDistinctStatesWithoutDuplicatedData() {
        val idle: AlbumUiState = AlbumUiState.Idle
        val loading: AlbumUiState = AlbumUiState.Loading
        val empty: AlbumUiState = AlbumUiState.Empty
        val error: AlbumUiState = AlbumUiState.Error("falha")

        assertTrue(idle is AlbumUiState.Idle)
        assertTrue(loading is AlbumUiState.Loading)
        assertTrue(empty is AlbumUiState.Empty)
        assertTrue(error is AlbumUiState.Error)

        assertNotEquals(empty, error)
        assertNotEquals(idle, loading)
        assertNotEquals(loading, empty)

        assertTrue(loading !is AlbumUiState.Loaded)
        assertTrue(empty !is AlbumUiState.Error)
    }

    private fun album(sourceProvider: String?, sourceAlbumId: String?) = RecommendedAlbumResponse(
        id = "alb1",
        title = "Recovery",
        artist = "Eminem",
        sourceProvider = sourceProvider,
        sourceAlbumId = sourceAlbumId
    )

    private fun track(externalId: String) = YouTubeCatalogTrack(
        provider = "youtube",
        externalId = externalId,
        title = "Song $externalId",
        artist = "Eminem",
        album = "Recovery",
        durationSeconds = 200,
        artworkUrl = "",
        streamUrl = "https://host/stream/$externalId",
        trackNumber = 1
    )
}
