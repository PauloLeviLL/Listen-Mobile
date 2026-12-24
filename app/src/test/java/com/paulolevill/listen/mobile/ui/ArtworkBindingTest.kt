package com.paulolevill.listen.mobile.ui

import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.data.remote.toRecommendedTrackUi
import com.paulolevill.listen.mobile.ui.home.components.recommendedTrackArtworkUrl
import com.paulolevill.listen.mobile.ui.search.searchAlbumArtworkUrl
import com.paulolevill.listen.mobile.ui.search.searchArtistAvatarUrl
import com.paulolevill.listen.mobile.ui.search.searchTrackArtworkUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtworkBindingTest {

    @Test
    fun searchTrackArtworkUrlUsesProvidedTrackArtwork() {
        val track = track(artworkUrl = "https://img/track.jpg")

        assertEquals("https://img/track.jpg", searchTrackArtworkUrl(track))
    }

    @Test
    fun searchAlbumArtworkUrlUsesProvidedAlbumArtwork() {
        val album = RecommendedAlbumResponse(
            id = "alb1",
            title = "Álbum",
            artist = "Artista",
            artworkUrl = "https://img/album.jpg"
        )

        assertEquals("https://img/album.jpg", searchAlbumArtworkUrl(album))
    }

    @Test
    fun searchArtistAvatarUrlUsesProvidedAvatar() {
        val artist = ArtistCardDto(
            id = "a1",
            name = "Artista",
            avatarUrl = "https://img/artist.jpg"
        )

        assertEquals("https://img/artist.jpg", searchArtistAvatarUrl(artist))
    }

    @Test
    fun missingSearchArtworkUrlsFallBackToNullModel() {
        assertNull(searchTrackArtworkUrl(track(artworkUrl = "")))
        assertNull(searchTrackArtworkUrl(track(artworkUrl = "   ")))
        assertNull(
            searchAlbumArtworkUrl(
                RecommendedAlbumResponse(
                    id = "alb1",
                    title = "Álbum",
                    artist = "Artista",
                    artworkUrl = ""
                )
            )
        )
        assertNull(
            searchArtistAvatarUrl(
                ArtistCardDto(
                    id = "a1",
                    name = "Artista",
                    avatarUrl = ""
                )
            )
        )
    }

    @Test
    fun trendingPreservesAndUsesArtworkUrlFromTrackMapping() {
        val ui = track(artworkUrl = "https://img/trending.jpg").toRecommendedTrackUi()

        assertEquals("https://img/trending.jpg", ui.artworkUrl)
        assertEquals("https://img/trending.jpg", recommendedTrackArtworkUrl(ui))
    }

    @Test
    fun missingTrendingArtworkFallsBackToNullModel() {
        val ui = track(artworkUrl = "").toRecommendedTrackUi()

        assertEquals("", ui.artworkUrl)
        assertNull(recommendedTrackArtworkUrl(ui))
    }

    private fun track(artworkUrl: String) = YouTubeCatalogTrack(
        provider = "youtube",
        externalId = "t1",
        title = "Música",
        artist = "Artista",
        album = "",
        durationSeconds = 180,
        artworkUrl = artworkUrl,
        streamUrl = "https://host/stream/t1",
        trackNumber = null
    )
}
