package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.ListenApi
import com.paulolevill.listen.mobile.data.remote.dto.CreatePlaylistRequest
import com.paulolevill.listen.mobile.data.remote.dto.UpdatePlaylistRequest

/**
 * Implementação de [RemotePlaylistSource] sobre o [ListenApi] existente.
 *
 * A autenticação continua sendo responsabilidade do AuthInterceptor
 * (cliente OkHttp compartilhado do ApiClient); nenhuma infraestrutura
 * Retrofit/OkHttp/auth é duplicada aqui. Erros HTTP, falhas de rede,
 * timeout e respostas inválidas fluem pelo ApiResult padrão do projeto.
 *
 * Escrita (C3): create/rename/delete usam os endpoints já declarados no
 * ListenApi. O rename envia apenas o nome ([UpdatePlaylistRequest] omite
 * os campos nulos, preservando descrição e visibilidade no servidor);
 * visibilidade e faixas permanecem fora do escopo. O trim do nome segue
 * a semântica do repositório local.
 */
class RemotePlaylistRepository(
    private val api: ListenApi
) : RemotePlaylistSource {

    override suspend fun getPlaylists(): ApiResult<List<Playlist>> =
        mapResult(ApiClient.safeApiCall { api.getPlaylists() }) { summaries ->
            summaries.map { PlaylistMapper.toPlaylist(it) }
        }

    override suspend fun getPlaylistDetail(playlistId: String): ApiResult<RemotePlaylistDetail> =
        mapResult(ApiClient.safeApiCall { api.getPlaylist(playlistId) }) { detail ->
            RemotePlaylistDetail(
                playlist = PlaylistMapper.toPlaylist(detail),
                tracks = detail.tracks
            )
        }

    override suspend fun createPlaylist(name: String): ApiResult<Playlist> =
        mapResult(ApiClient.safeApiCall {
            api.createPlaylist(CreatePlaylistRequest(name = name.trim()))
        }) { summary ->
            PlaylistMapper.toPlaylist(summary)
        }

    override suspend fun renamePlaylist(id: String, newName: String): ApiResult<Playlist> =
        mapResult(ApiClient.safeApiCall {
            api.updatePlaylist(id, UpdatePlaylistRequest(name = newName.trim()))
        }) { summary ->
            PlaylistMapper.toPlaylist(summary)
        }

    override suspend fun deletePlaylist(id: String): ApiResult<Unit> =
        ApiClient.safeApiCall { api.deletePlaylist(id) }

    private fun <T, R> mapResult(
        result: ApiResult<T>,
        transform: (T) -> R
    ): ApiResult<R> = when (result) {
        is ApiResult.Success -> ApiResult.Success(transform(result.data))
        is ApiResult.HttpError -> result
        is ApiResult.NetworkError -> result
        is ApiResult.Timeout -> result
        is ApiResult.InvalidResponse -> result
    }
}