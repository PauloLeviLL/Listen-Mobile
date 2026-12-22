package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.remote.ApiResult
import kotlinx.coroutines.CompletableDeferred

/**
 * Fake em memória de [RemotePlaylistSource] para testes JVM.
 *
 * Os gates (CompletableDeferred) permitem segurar respostas em voo e
 * testar de forma determinística a troca de conta e o descarte de
 * respostas atrasadas.
 */
class FakeRemotePlaylistSource : RemotePlaylistSource {

    var playlistsResult: ApiResult<List<Playlist>> = ApiResult.Success(emptyList())

    var detailResult: ApiResult<RemotePlaylistDetail> = ApiResult.Success(
        RemotePlaylistDetail(
            playlist = Playlist(id = "detail", name = "Detalhe", createdAt = 0L),
            tracks = emptyList()
        )
    )

    var playlistsGate: CompletableDeferred<Unit>? = null

    var detailGate: CompletableDeferred<Unit>? = null

    var getPlaylistsCalls = 0
        private set

    var getPlaylistDetailCalls = 0
        private set

    var lastDetailPlaylistId: String? = null
        private set

    override suspend fun getPlaylists(): ApiResult<List<Playlist>> {
        getPlaylistsCalls++
        playlistsGate?.await()
        return playlistsResult
    }

    override suspend fun getPlaylistDetail(playlistId: String): ApiResult<RemotePlaylistDetail> {
        getPlaylistDetailCalls++
        lastDetailPlaylistId = playlistId
        detailGate?.await()
        return detailResult
    }
}