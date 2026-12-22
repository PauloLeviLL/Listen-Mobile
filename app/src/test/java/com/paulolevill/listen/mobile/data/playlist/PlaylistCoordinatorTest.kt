package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Testes do coordinator no contexto local (deslogado), herdados da C1 e
 * adaptados à C3: create/rename viraram suspend e retornam
 * [PlaylistWriteResult]; a semântica local (trim, null para id
 * desconhecido, defaults do modelo) é preservada.
 */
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
    fun getPlaylists_delegatesToLocalSource() = runTest {
        coordinator.createPlaylist("Primeira")

        val playlists = coordinator.getPlaylists()

        assertEquals(1, playlists.size)
        // A criação local republica a lista pelo coordinator (C3) + a
        // leitura explícita abaixo.
        assertEquals(2, source.getPlaylistsCalls)
    }

    @Test
    fun createPlaylist_delegatesAndPreservesLocalDefaults() = runTest {
        val result = coordinator.createPlaylist("  Minha playlist  ")

        assertTrue(result is PlaylistWriteResult.Success)
        val playlist = (result as PlaylistWriteResult.Success).playlist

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
    fun createPlaylist_accumulatesInList() = runTest {
        coordinator.createPlaylist("Uma")
        coordinator.createPlaylist("Duas")

        val names = coordinator.getPlaylists().map { it.name }

        assertEquals(listOf("Uma", "Duas"), names)
    }

    @Test
    fun renamePlaylist_delegatesAndUpdatesName() = runTest {
        val created = (coordinator.createPlaylist("Original")
            as PlaylistWriteResult.Success).playlist

        val result = coordinator.renamePlaylist(created.id, "  Novo nome  ")

        assertTrue(result is PlaylistWriteResult.Success)
        val renamed = (result as PlaylistWriteResult.Success).playlist

        assertEquals("Novo nome", renamed.name)
        assertEquals(1, source.renamePlaylistCalls)
        assertEquals("Novo nome", coordinator.getPlaylists().single().name)
    }

    @Test
    fun renamePlaylist_rejectsBlankNameWithoutChangingList() = runTest {
        coordinator.createPlaylist("Original")

        val result = coordinator.renamePlaylist("fake-1", "   ")

        assertTrue(result is PlaylistWriteResult.Error)
        assertEquals(0, source.renamePlaylistCalls)
        assertEquals("Original", coordinator.getPlaylists().single().name)
    }

    @Test
    fun renamePlaylist_returnsErrorForUnknownId() = runTest {
        val result = coordinator.renamePlaylist("inexistente", "Novo")

        assertTrue(result is PlaylistWriteResult.Error)
        assertEquals(
            "Não foi possível renomear a playlist.",
            (result as PlaylistWriteResult.Error).message
        )
    }

    @Test
    fun updateCover_delegatesAndSetsCoverId() = runTest {
        val created = (coordinator.createPlaylist("Com capa")
            as PlaylistWriteResult.Success).playlist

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
    fun updateVisibility_delegatesAndSetsFlag() = runTest {
        val created = (coordinator.createPlaylist("Visível")
            as PlaylistWriteResult.Success).playlist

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