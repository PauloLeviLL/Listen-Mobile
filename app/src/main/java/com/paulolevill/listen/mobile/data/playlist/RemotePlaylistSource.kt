package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack

/**
 * Detalhe remoto de uma playlist: metadados já mapeados para o modelo
 * local [Playlist] + faixas verdadeiras retornadas pela API.
 */
data class RemotePlaylistDetail(
    val playlist: Playlist,
    val tracks: List<YouTubeCatalogTrack>
)

/**
 * Fonte remota de playlists autenticadas.
 *
 * Simétrica a [LocalPlaylistSource]: é a seam que permite testar o
 * [PlaylistCoordinator] na JVM com respostas determinísticas
 * (troca de conta, resposta atrasada, retry), sem rede.
 *
 * Leitura desde a C2; escrita (create/rename/delete) desde a C3. A
 * exclusão local não tem equivalente remoto — é uma operação somente
 * da conta autenticada (decisão C1: o repositório local não exclui).
 */
interface RemotePlaylistSource {

    suspend fun getPlaylists(): ApiResult<List<Playlist>>

    suspend fun getPlaylistDetail(playlistId: String): ApiResult<RemotePlaylistDetail>

    suspend fun createPlaylist(name: String): ApiResult<Playlist>

    suspend fun renamePlaylist(id: String, newName: String): ApiResult<Playlist>

    suspend fun deletePlaylist(id: String): ApiResult<Unit>
}