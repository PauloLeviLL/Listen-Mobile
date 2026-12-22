package com.paulolevill.listen.mobile.data.playlist

/**
 * Operações locais de playlist expostas ao [PlaylistCoordinator].
 *
 * Implementada de maneira aditiva por [PlaylistRepository] (SharedPreferences);
 * nenhuma responsabilidade de persistência migra para o coordinator.
 *
 * Decisões de escopo (Fase C1):
 * - `getNextPlaylistNumber()` não integra a interface: nenhum chamador de
 *   produção o utiliza (a numeração sugerida vem de `playlists.size + 1`
 *   na UI); o método permanece público no repositório.
 * - Exclusão local não integra a interface: não existe operação de exclusão
 *   no repositório atual e nenhuma operação é inventada nesta etapa.
 * - A semântica (trim do nome, null para id desconhecido e nomes em branco,
 *   defaults do modelo [Playlist]) é exatamente a do repositório atual.
 */
interface LocalPlaylistSource {

    fun getPlaylists(): List<Playlist>

    fun createPlaylist(name: String): Playlist

    fun renamePlaylist(id: String, newName: String): Playlist?

    fun updateCover(id: String, coverId: String?): Playlist?

    fun updateVisibility(id: String, isPublic: Boolean): Playlist?
}