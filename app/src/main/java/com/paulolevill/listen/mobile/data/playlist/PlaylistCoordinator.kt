package com.paulolevill.listen.mobile.data.playlist

/**
 * Camada de coordenação de playlists.
 *
 * Na Fase C1 delega exclusivamente à fonte local ([LocalPlaylistSource]),
 * preservando o comportamento atual do aplicativo; nenhuma tela a consome
 * ainda — a integração na UI ocorre na C2.
 *
 * A delegação é fina de propósito: na C2 uma fonte remota entra como
 * dependência adicional deste coordinator, sem reescrever esta camada.
 * Nenhuma chamada de API, autenticação, migração, cache remoto ou
 * sincronização é introduzida nesta etapa.
 */
class PlaylistCoordinator(
    private val localSource: LocalPlaylistSource
) {

    fun getPlaylists(): List<Playlist> = localSource.getPlaylists()

    fun createPlaylist(name: String): Playlist = localSource.createPlaylist(name)

    fun renamePlaylist(id: String, newName: String): Playlist? =
        localSource.renamePlaylist(id, newName)

    fun updateCover(id: String, coverId: String?): Playlist? =
        localSource.updateCover(id, coverId)

    fun updateVisibility(id: String, isPublic: Boolean): Playlist? =
        localSource.updateVisibility(id, isPublic)
}