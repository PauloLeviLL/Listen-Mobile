package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.ListenApi

/**
 * Implementação de [RemotePlaylistSource] sobre o [ListenApi] existente.
 *
 * A autenticação continua sendo responsabilidade do AuthInterceptor
 * (cliente OkHttp compartilhado do ApiClient); nenhuma infraestrutura
 * Retrofit/OkHttp/auth é duplicada aqui. Erros HTTP, falhas de rede,
 * timeout e respostas inválidas fluem pelo ApiResult padrão do projeto.
 *
 * Operações de escrita (create/rename/delete/visibilidade/faixas) não
 * pertencem a esta fase (C2 = somente leitura).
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