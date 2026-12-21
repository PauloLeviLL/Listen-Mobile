package com.paulolevill.listen.mobile.ui.album

import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.ui.artist.ArtistSelectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AlbumSelectionStateTest {

    @Test
    fun selectedAlbumIsNullInitially() {
        assertNull(AlbumSelectionState().selectedAlbum)
    }

    @Test
    fun openStoresSelectedAlbum() {
        val selection = AlbumSelectionState()
        val album = album("Recovery")

        selection.open(album)

        assertSame(album, selection.selectedAlbum)
    }

    @Test
    fun closeClearsSelectedAlbum() {
        val selection = AlbumSelectionState()
        selection.open(album("Recovery"))

        selection.close()

        assertNull(selection.selectedAlbum)
    }

    @Test
    fun reopeningReplacesPreviousSelection() {
        val selection = AlbumSelectionState()
        selection.open(album("Recovery"))

        selection.open(album("The Eminem Show"))

        assertEquals("The Eminem Show", selection.selectedAlbum?.title)
    }

    @Test
    fun openSecondAlbumAfterClosingFirst() {
        val selection = AlbumSelectionState()
        selection.open(album("Recovery"))
        selection.close()

        selection.open(album("The Eminem Show"))

        assertEquals("The Eminem Show", selection.selectedAlbum?.title)
    }

    @Test
    fun openingAlbumOverArtistPreservesArtistForReturn() {
        val artistSelection = ArtistSelectionState()
        val albumSelection = AlbumSelectionState()
        val artist = artist("Eminem")
        val album = album("Recovery")

        artistSelection.open(artist)
        albumSelection.open(album)

        assertSame(artist, artistSelection.selectedArtist)
        assertSame(album, albumSelection.selectedAlbum)
    }

    @Test
    fun closingAlbumReturnsToArtistWithoutLosingIt() {
        val artistSelection = ArtistSelectionState()
        val albumSelection = AlbumSelectionState()
        artistSelection.open(artist("Eminem"))
        albumSelection.open(album("Recovery"))

        albumSelection.close()

        assertNull(albumSelection.selectedAlbum)
        assertEquals("Eminem", artistSelection.selectedArtist?.name)
    }

    @Test
    fun closingAlbumFromSearchLeavesNoArtistSelected() {
        val artistSelection = ArtistSelectionState()
        val albumSelection = AlbumSelectionState()

        albumSelection.open(album("Recovery"))
        albumSelection.close()

        assertNull(albumSelection.selectedAlbum)
        assertNull(artistSelection.selectedArtist)
    }

    @Test
    fun tabSwitchClosesArtistAndAlbumSelections() {
        val artistSelection = ArtistSelectionState()
        val albumSelection = AlbumSelectionState()
        artistSelection.open(artist("Eminem"))
        albumSelection.open(album("Recovery"))

        artistSelection.close()
        albumSelection.close()

        assertNull(artistSelection.selectedArtist)
        assertNull(albumSelection.selectedAlbum)
    }

    private fun album(title: String) = RecommendedAlbumResponse(
        id = "album-$title",
        title = title,
        artist = "Eminem",
        sourceProvider = "deezer",
        sourceAlbumId = "103248"
    )

    private fun artist(name: String) = ArtistCardDto(
        id = "artist-$name",
        name = name,
        subtitle = "Artista"
    )
}
