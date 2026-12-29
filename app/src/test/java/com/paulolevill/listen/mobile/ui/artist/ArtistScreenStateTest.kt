package com.paulolevill.listen.mobile.ui.artist

import com.paulolevill.listen.mobile.data.remote.ArtistProfileUiState
import com.paulolevill.listen.mobile.data.remote.DiscographyUiState
import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistScreenStateTest {

    private fun artist(name: String = "João Pedro"): ArtistCardDto {
        return ArtistCardDto(
            id = "a1",
            name = name,
            subtitle = "Artista"
        )
    }

    @Test
    fun openStoresSelectedArtist() {
        val selection = ArtistSelectionState()
        val artist = artist()

        selection.open(artist)

        assertSame(artist, selection.selectedArtist)
    }

    @Test
    fun closeReturnsToPreviousScreenWithoutKeepingArtist() {
        val selection = ArtistSelectionState()
        selection.open(artist())

        selection.close()

        assertNull(selection.selectedArtist)
    }

    @Test
    fun reopeningReplacesPreviousSelection() {
        val selection = ArtistSelectionState()
        val second = artist("Segundo Artista")
        selection.open(artist("Primeiro Artista"))
        selection.close()

        selection.open(second)

        assertSame(second, selection.selectedArtist)
        assertEquals("Segundo Artista", selection.selectedArtist?.name)
    }

    @Test
    fun loadingStatesDoNotDuplicateProfileData() {
        val idle: ArtistProfileUiState = ArtistProfileUiState.Idle
        val loading: ArtistProfileUiState = ArtistProfileUiState.LoadingProfile

        assertTrue(idle is ArtistProfileUiState.Idle)
        assertTrue(loading is ArtistProfileUiState.LoadingProfile)
        assertTrue(idle !== loading)
        assertTrue(loading !is ArtistProfileUiState.ProfileLoaded)

        val discographyLoading: DiscographyUiState = DiscographyUiState.Loading
        assertTrue(discographyLoading !is DiscographyUiState.Success)
        assertTrue(discographyLoading !is DiscographyUiState.Error)
    }

    @Test
    fun partialDiscographyFailurePreservesProfileData() {
        val state: ArtistProfileUiState = ArtistProfileUiState.ProfileLoaded(
            profile = ArtistProfileResponse(name = "Eminem", subtitle = "Artista"),
            discography = DiscographyUiState.Error(
                "Não foi possível carregar a discografia."
            )
        )

        assertTrue(state is ArtistProfileUiState.ProfileLoaded)
        val loaded = state as ArtistProfileUiState.ProfileLoaded
        assertEquals("Eminem", loaded.profile.name)
        assertTrue(loaded.discography is DiscographyUiState.Error)
    }

    @Test
    fun emptyDiscographyIsRepresentedAsSuccess() {
        val empty = DiscographyUiState.Success(emptyList())
        val album = RecommendedAlbumResponse(
            id = "alb1",
            title = "Recovery",
            artist = "Eminem"
        )
        val loaded = ArtistProfileUiState.ProfileLoaded(
            profile = ArtistProfileResponse(name = "Eminem"),
            discography = DiscographyUiState.Success(listOf(album))
        )

        assertTrue(empty.albums.isEmpty())
        assertEquals(
            "alb1",
            (loaded.discography as DiscographyUiState.Success).albums.single().id
        )
    }

    @Test
    fun resolveArtistImageUrlAcceptsValidHttpAndHttpsUrlsAndTrimsWhitespace() {
        assertEquals(
            "https://yt3.googleusercontent.com/artist-banner=w2560",
            resolveArtistImageUrl("  https://yt3.googleusercontent.com/artist-banner=w2560  ")
        )
        assertEquals(
            "http://img.example.com/avatar.jpg",
            resolveArtistImageUrl("http://img.example.com/avatar.jpg")
        )
    }

    @Test
    fun resolveArtistImageUrlRejectsEmptyRelativeAndUnsupportedUrls() {
        assertNull(resolveArtistImageUrl(null))
        assertNull(resolveArtistImageUrl(""))
        assertNull(resolveArtistImageUrl("   "))
        assertNull(resolveArtistImageUrl("/relative/path.jpg"))
        assertNull(resolveArtistImageUrl("ftp://img.example.com/avatar.jpg"))
        assertNull(resolveArtistImageUrl("not a valid url"))
        assertNull(resolveArtistImageUrl("https:///missing-host.jpg"))
    }
}
