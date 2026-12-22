package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthUiState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlaylistCoordinatorTest {

    private lateinit var source: FakeLocalPlaylistSource
    private lateinit var coordinator: PlaylistCoordinator

    @Before
    fun setUp() {
        source = FakeLocalPlaylistSource()
        coordinator = PlaylistCoordinator(
            localSource = source,
            remoteSource = FakeRemotePlaylistSource(),
            coverStore = InMemoryPlaylistCoverStore(),
            authState = MutableStateFlow(AuthUiState.LoggedOut)
        )
    }

    @Test
    fun getPlaylists_returnsEmptyListInitially() {
        assertTrue(coordinator.getPlaylists().isEmpty())
        assertEquals(1, source.getPlaylistsCalls)
    }

    @Test
    fun getPlaylists_delegatesToLocalSource() {
        coordinator.createPlaylist("Primeira")

        val playlists = coordinator.getPlaylists()

        assertEquals(1, playlists.size)
        assertEquals(1, source.getPlaylistsCalls)
    }

    @Test
    fun createPlaylist_delegatesAndPreservesLocalDefaults() {
        val playlist = coordinator.createPlaylist("  Minha playlist  ")

        assertEquals("Minha playlist", playlist.name)
        assertEquals(1, source.createPlaylistCalls)
        assertTrue(playlist.id.isNotBlank())

        val stored = coordinator.getPlaylists().single()
        assertEquals(playlist, stored)

        // Defaults do modelo local preservados (semântica atual do app).
        assertFalse(playlist.isRemote)
        assertTrue(playlist.isPublic)
        assertNull(playlist.coverId)
        assertNull(playlist.description)
        assertEquals(0, playlist.trackCount)
        assertNull(playlist.coverUrl)
        assertNull(playlist.updatedAtUtc)
    }

    @Test
    fun createPlaylist_accumulatesInList() {
        coordinator.createPlaylist("Uma")
        coordinator.createPlaylist("Duas")

        val names = coordinator.getPlaylists().map { it.name }

        assertEquals(listOf("Uma", "Duas"), names)
    }

    @Test
    fun renamePlaylist_delegatesAndUpdatesName() {
        val created = coordinator.createPlaylist("Original")

        val renamed = coordinator.renamePlaylist(created.id, "  Novo nome  ")

        assertNotNull(renamed)
        assertEquals("Novo nome", renamed!!.name)
        assertEquals(1, source.renamePlaylistCalls)
        assertEquals("Novo nome", coordinator.getPlaylists().single().name)
    }

    @Test
    fun renamePlaylist_returnsNullForBlankName() {
        val created = coordinator.createPlaylist("Original")

        val renamed = coordinator.renamePlaylist(created.id, "   ")

        assertNull(renamed)
        assertEquals("Original", coordinator.getPlaylists().single().name)
    }

    @Test
    fun renamePlaylist_returnsNullForUnknownId() {
        assertNull(coordinator.renamePlaylist("inexistente", "Novo"))
    }

    @Test
    fun updateCover_delegatesAndSetsCoverId() {
        val created = coordinator.createPlaylist("Com capa")

        val withCover = coordinator.updateCover(created.id, "sunset")
        assertNotNull(withCover)
        assertEquals("sunset", withCover!!.coverId)

        val withoutCover = coordinator.updateCover(created.id, null)
        assertNotNull(withoutCover)
        assertNull(withoutCover!!.coverId)

        assertEquals(2, source.updateCoverCalls)
    }

    @Test
    fun updateCover_returnsNullForUnknownId() {
        assertNull(coordinator.updateCover("inexistente", "ocean"))
    }

    @Test
    fun updateVisibility_delegatesAndSetsFlag() {
        val created = coordinator.createPlaylist("Visível")

        val privatePlaylist = coordinator.updateVisibility(created.id, false)
        assertNotNull(privatePlaylist)
        assertFalse(privatePlaylist!!.isPublic)

        val publicPlaylist = coordinator.updateVisibility(created.id, true)
        assertNotNull(publicPlaylist)
        assertTrue(publicPlaylist!!.isPublic)

        assertEquals(2, source.updateVisibilityCalls)
    }

    @Test
    fun updateVisibility_returnsNullForUnknownId() {
        assertNull(coordinator.updateVisibility("inexistente", false))
    }
}