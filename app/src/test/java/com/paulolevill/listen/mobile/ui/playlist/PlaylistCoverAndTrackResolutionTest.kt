package com.paulolevill.listen.mobile.ui.playlist

import com.paulolevill.listen.mobile.data.playlist.PlaylistMapper
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistCoverResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistDetailResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistCoverAndTrackResolutionTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `customCoverUrl tem prioridade sobre coverUrl e coverId`() {
        assertEquals(
            "https://cdn.example.com/custom.png",
            resolvePlaylistCoverUrl(
                coverId = "sunset",
                coverUrl = "https://tracks.example.com/auto.jpg",
                customCoverUrl = "  https://cdn.example.com/custom.png  "
            )
        )
    }

    @Test
    fun `coverUrl automatica prevalece sobre coverId local quando nao ha customCoverUrl`() {
        assertEquals(
            "https://example.com/cover.jpg",
            resolvePlaylistCoverUrl(
                coverId = "sunset",
                coverUrl = "  https://example.com/cover.jpg  ",
                customCoverUrl = null
            )
        )
    }

    @Test
    fun `usa fallback local ou placeholder quando nao ha URLs remotas`() {
        assertNull(
            resolvePlaylistCoverUrl(
                coverId = "sunset",
                coverUrl = "   ",
                customCoverUrl = null
            )
        )
        assertNull(
            resolvePlaylistCoverUrl(
                coverId = null,
                coverUrl = null,
                customCoverUrl = null
            )
        )
    }

    @Test
    fun `retorna fallback nulo quando coverUrl e customCoverUrl estao vazias`() {
        assertNull(resolvePlaylistCoverUrl(coverId = null, coverUrl = "", customCoverUrl = null))
        assertNull(resolvePlaylistCoverUrl(coverId = null, coverUrl = "   ", customCoverUrl = "  "))
        assertNull(resolvePlaylistCoverUrl(coverId = null, coverUrl = null, customCoverUrl = null))
    }

    @Test
    fun `preserva artworkUrl da musica e trata URLs vazias`() {
        val withArtwork = YouTubeCatalogTrack(
            provider = "youtube",
            externalId = "id-1",
            title = "Track 1",
            artist = "Artist 1",
            artworkUrl = "  https://example.com/track.jpg  "
        )
        val withoutArtwork = withArtwork.copy(artworkUrl = "   ")

        assertEquals("https://example.com/track.jpg", playlistTrackArtworkUrl(withArtwork))
        assertNull(playlistTrackArtworkUrl(withoutArtwork))
    }

    @Test
    fun `mapper preserva customCoverUrl e fallback automatico no resumo e detalhe`() {
        val track = YouTubeCatalogTrack(
            provider = "youtube",
            externalId = "vid-123",
            title = "Song",
            artist = "Artist",
            artworkUrl = "  https://example.com/art.jpg  "
        )
        val detailWithCustom = PlaylistDetailResponse(
            id = "pl-1",
            name = "Favoritas",
            tracks = listOf(track),
            customCoverUrl = "  https://cdn.example.com/custom.png  ",
            coverUrl = "https://cdn.example.com/custom.png"
        )
        val mappedCustom = PlaylistMapper.toPlaylist(detailWithCustom)
        assertEquals("https://cdn.example.com/custom.png", mappedCustom.customCoverUrl)
        assertEquals("https://cdn.example.com/custom.png", mappedCustom.coverUrl)
        assertNull(mappedCustom.coverId)

        val detailFallback = PlaylistDetailResponse(
            id = "pl-1",
            name = "Favoritas",
            tracks = listOf(track)
        )
        val mappedFallback = PlaylistMapper.toPlaylist(detailFallback)
        assertNull(mappedFallback.customCoverUrl)
        assertEquals("https://example.com/art.jpg", mappedFallback.coverUrl)

        val summary = PlaylistSummaryResponse(
            id = "pl-1",
            name = "Favoritas",
            coverUrl = "  https://example.com/summary.jpg  ",
            customCoverUrl = null
        )
        val mappedSummary = PlaylistMapper.toPlaylist(summary)
        assertNull(mappedSummary.customCoverUrl)
        assertEquals("https://example.com/summary.jpg", mappedSummary.coverUrl)
    }

    @Test
    fun `desserializacao tolera customCoverUrl e coverUrl presentes nulos ou ausentes`() {
        val legacySummary = json.decodeFromString(
            PlaylistSummaryResponse.serializer(),
            """{"id":"p1","name":"Antiga","trackCount":2}"""
        )
        assertNull(legacySummary.customCoverUrl)
        assertNull(legacySummary.coverUrl)

        val fullSummary = json.decodeFromString(
            PlaylistSummaryResponse.serializer(),
            """{"id":"p2","name":"Com capa","trackCount":2,"coverUrl":"https://cdn.example.com/c.png","customCoverUrl":"https://cdn.example.com/c.png"}"""
        )
        assertEquals("https://cdn.example.com/c.png", fullSummary.customCoverUrl)
        assertEquals("https://cdn.example.com/c.png", fullSummary.coverUrl)

        val coverResp = json.decodeFromString(
            PlaylistCoverResponse.serializer(),
            """{"playlistId":"p2","customCoverUrl":null,"coverUrl":"https://tracks.example.com/1.jpg"}"""
        )
        assertEquals("p2", coverResp.playlistId)
        assertNull(coverResp.customCoverUrl)
        assertEquals("https://tracks.example.com/1.jpg", coverResp.coverUrl)
    }
}
