package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTrendingStateTest {

    private fun track(
        externalId: String = "t1",
        title: String = "Song A",
        artist: String = "Artist A",
        streamUrl: String = "https://host/stream/t1",
        artworkUrl: String = "https://img/t1.jpg"
    ) = YouTubeCatalogTrack(
        provider = "youtube",
        externalId = externalId,
        title = title,
        artist = artist,
        album = "",
        durationSeconds = 200,
        artworkUrl = artworkUrl,
        streamUrl = streamUrl,
        trackNumber = null
    )

    @Test
    fun toRecommendedTrackUi_mapsIdTitleArtistAndNullCover() {
        val ui = track().toRecommendedTrackUi()

        assertEquals("t1", ui.id)
        assertEquals("Song A", ui.title)
        assertEquals("Artist A", ui.artist)
        assertNull(ui.cover)
    }

    @Test
    fun toRecommendedTrackUi_preservesIdentityAndMetadataWithoutUsingStreamUrl() {
        val ui = track(
            streamUrl = "https://host/stream/secret",
            artworkUrl = "https://img/secret.jpg"
        ).toRecommendedTrackUi()

        assertNull(ui.cover)
        assertEquals("t1", ui.id)
        assertEquals("youtube", ui.provider)
        assertEquals("t1", ui.externalId)
        assertEquals("Song A", ui.title)
        assertEquals("https://img/secret.jpg", ui.artworkUrl)

        val catalogTrack = ui.toCatalogTrack()
        assertEquals("youtube", catalogTrack.provider)
        assertEquals("t1", catalogTrack.externalId)
        assertEquals("Song A", catalogTrack.title)
        assertEquals(200, catalogTrack.durationSeconds)
        assertEquals("", catalogTrack.streamUrl)
    }

    @Test
    fun toRecommendedTracksUi_mapsEachTrack() {
        val ui = listOf(track("t1"), track("t2", title = "Song B")).toRecommendedTracksUi()

        assertEquals(2, ui.size)
        assertEquals("t1", ui.first().id)
        assertEquals("Song B", ui.last().title)
    }

    @Test
    fun state_mapsNonEmptySuccessToMappedTracks() {
        val state = HomeTrendingLoadResult.state(ApiResult.Success(listOf(track())))

        assertTrue(state is HomeTrendingUiState.Success)
        val success = state as HomeTrendingUiState.Success
        assertEquals(1, success.tracks.size)
        assertEquals("t1", success.tracks.first().id)
        assertNull(success.tracks.first().cover)
    }

    @Test
    fun state_mapsEmptySuccessToEmpty() {
        val state = HomeTrendingLoadResult.state(ApiResult.Success(emptyList()))

        assertTrue(state is HomeTrendingUiState.Empty)
    }

    @Test
    fun state_mapsHttpErrorToError() {
        val state = HomeTrendingLoadResult.state(ApiResult.HttpError(500, null))

        assertTrue(state is HomeTrendingUiState.Error)
        assertTrue((state as HomeTrendingUiState.Error).message.isNotBlank())
    }

    @Test
    fun state_mapsNetworkTimeoutAndInvalidToError() {
        assertTrue(HomeTrendingLoadResult.state(ApiResult.NetworkError(null)) is HomeTrendingUiState.Error)
        assertTrue(HomeTrendingLoadResult.state(ApiResult.Timeout(null)) is HomeTrendingUiState.Error)
        assertTrue(HomeTrendingLoadResult.state(ApiResult.InvalidResponse(null)) is HomeTrendingUiState.Error)
    }

    @Test
    fun statesAreDistinctWithoutDuplicatedData() {
        val idle: HomeTrendingUiState = HomeTrendingUiState.Idle
        val loading: HomeTrendingUiState = HomeTrendingUiState.Loading
        val empty: HomeTrendingUiState = HomeTrendingUiState.Empty
        val error: HomeTrendingUiState = HomeTrendingUiState.Error("falha")
        val success: HomeTrendingUiState =
            HomeTrendingUiState.Success(listOf(track().toRecommendedTrackUi()))

        assertTrue(idle is HomeTrendingUiState.Idle)
        assertTrue(loading is HomeTrendingUiState.Loading)
        assertTrue(empty is HomeTrendingUiState.Empty)
        assertTrue(error is HomeTrendingUiState.Error)
        assertTrue(success is HomeTrendingUiState.Success)

        assertNotEquals(idle, loading)
        assertNotEquals(empty, error)
        assertTrue(loading !is HomeTrendingUiState.Success)
        assertTrue(empty !is HomeTrendingUiState.Success)
    }
}
