package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.remote.dto.PlaylistDetailResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class PlaylistMapperTest {

    @Test
    fun mapsSummaryToPlaylist() {
        val summary = PlaylistSummaryResponse(
            id = "11111111-2222-3333-4444-555555555555",
            name = "Favoritas",
            description = "Minhas favoritas",
            trackCount = 3,
            coverUrl = "https://img/capa.jpg",
            updatedAtUtc = "2026-12-14T14:00:00Z"
        )

        val playlist = PlaylistMapper.toPlaylist(summary)

        assertEquals("11111111-2222-3333-4444-555555555555", playlist.id)
        assertEquals("Favoritas", playlist.name)
        assertEquals("Minhas favoritas", playlist.description)
        assertEquals(3, playlist.trackCount)
        assertEquals("https://img/capa.jpg", playlist.coverUrl)
        assertEquals(
            Instant.parse("2026-12-14T14:00:00Z").toEpochMilli(),
            playlist.createdAt
        )
        assertEquals(
            Instant.parse("2026-12-14T14:00:00Z").toEpochMilli(),
            playlist.updatedAtUtc
        )
        assertNull(playlist.coverId)
        assertFalse(playlist.isPublic)
        assertTrue(playlist.isRemote)
    }

    @Test
    fun mapsDetailToPlaylistUsingFirstTrackAsCover() {
        val detail = PlaylistDetailResponse(
            id = "a1",
            name = "Favoritas",
            description = null,
            updatedAtUtc = "2026-12-14T14:00:00Z",
            tracks = listOf(
                track("v1", artworkUrl = "https://img/primeira.jpg"),
                track("v2", artworkUrl = "https://img/segunda.jpg")
            )
        )

        val playlist = PlaylistMapper.toPlaylist(detail)

        assertEquals(2, playlist.trackCount)
        assertEquals("https://img/primeira.jpg", playlist.coverUrl)
        assertTrue(playlist.isRemote)
    }

    @Test
    fun mapsDetailWithBlankArtworkToNullCover() {
        val detail = PlaylistDetailResponse(
            id = "a1",
            name = "Vazia",
            updatedAtUtc = "2026-12-14T14:00:00Z",
            tracks = listOf(track("v1", artworkUrl = ""))
        )

        val playlist = PlaylistMapper.toPlaylist(detail)

        assertNull(playlist.coverUrl)
        assertEquals(1, playlist.trackCount)
    }

    @Test
    fun invalidTimestampFallsBackToZero() {
        val summary = PlaylistSummaryResponse(
            id = "a1",
            name = "Invalida",
            updatedAtUtc = "not-a-date"
        )

        val playlist = PlaylistMapper.toPlaylist(summary)

        assertEquals(0L, playlist.createdAt)
        assertNull(playlist.updatedAtUtc)
    }

    @Test
    fun emptyTimestampFallsBackToZero() {
        val summary = PlaylistSummaryResponse(
            id = "a1",
            name = "Sem data",
            updatedAtUtc = ""
        )

        val playlist = PlaylistMapper.toPlaylist(summary)

        assertEquals(0L, playlist.createdAt)
        assertNull(playlist.updatedAtUtc)
    }

    @Test
    fun parseTimestampHandlesFractionalSeconds() {
        val millis = PlaylistMapper.parseTimestampToEpochMillis(
            "2026-12-14T14:00:00.1234567Z"
        )

        assertNotNull(millis)
        assertEquals(
            Instant.parse("2026-12-14T14:00:00.1234567Z").toEpochMilli(),
            millis
        )
    }

    @Test
    fun parseTimestampReturnsNullForInvalidValue() {
        assertNull(PlaylistMapper.parseTimestampToEpochMillis("abc"))
        assertNull(PlaylistMapper.parseTimestampToEpochMillis(""))
    }

    @Test
    fun toTrackKeysPreservesOrderAndFields() {
        val keys = PlaylistMapper.toTrackKeys(
            listOf(
                track("v2"),
                track("v1")
            )
        )

        assertEquals(2, keys.size)
        assertEquals("v2", keys[0].externalId)
        assertEquals("youtube", keys[0].provider)
        assertEquals("v1", keys[1].externalId)
    }

    private fun track(
        externalId: String,
        artworkUrl: String = ""
    ) = YouTubeCatalogTrack(
        provider = "youtube",
        externalId = externalId,
        title = "Song $externalId",
        artist = "Eminem",
        album = "",
        durationSeconds = 200,
        artworkUrl = artworkUrl,
        streamUrl = "https://stream/$externalId"
    )
}