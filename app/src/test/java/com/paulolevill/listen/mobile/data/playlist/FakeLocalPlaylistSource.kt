package com.paulolevill.listen.mobile.data.playlist

/**
 * Fake em memória de [LocalPlaylistSource] para testes JVM.
 *
 * Replica a semântica do repositório real (trim do nome, null para id
 * desconhecido e nomes em branco, defaults do modelo [Playlist]) com ids
 * determinísticos e contadores de delegação para as asserções.
 */
class FakeLocalPlaylistSource : LocalPlaylistSource {

    private val playlists = mutableListOf<Playlist>()

    var getPlaylistsCalls = 0
        private set

    var createPlaylistCalls = 0
        private set

    var renamePlaylistCalls = 0
        private set

    var updateCoverCalls = 0
        private set

    var updateVisibilityCalls = 0
        private set

    override fun getPlaylists(): List<Playlist> {
        getPlaylistsCalls++
        return playlists.toList()
    }

    override fun createPlaylist(name: String): Playlist {
        createPlaylistCalls++

        val playlist = Playlist(
            id = "fake-${playlists.size + 1}",
            name = name.trim(),
            createdAt = 0L
        )

        playlists.add(playlist)

        return playlist
    }

    override fun renamePlaylist(id: String, newName: String): Playlist? {
        renamePlaylistCalls++

        val trimmedName = newName.trim()
        if (trimmedName.isBlank()) return null

        return update(id) { it.copy(name = trimmedName) }
    }

    override fun updateCover(id: String, coverId: String?): Playlist? {
        updateCoverCalls++
        return update(id) { it.copy(coverId = coverId) }
    }

    override fun updateVisibility(id: String, isPublic: Boolean): Playlist? {
        updateVisibilityCalls++
        return update(id) { it.copy(isPublic = isPublic) }
    }

    private fun update(
        id: String,
        transform: (Playlist) -> Playlist
    ): Playlist? {
        val index = playlists.indexOfFirst { it.id == id }

        if (index == -1) return null

        val updatedPlaylist = transform(playlists[index])
        playlists[index] = updatedPlaylist

        return updatedPlaylist
    }
}