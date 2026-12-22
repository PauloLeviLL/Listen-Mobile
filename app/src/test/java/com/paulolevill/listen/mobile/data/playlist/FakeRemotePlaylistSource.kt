package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.remote.ApiResult
import kotlinx.coroutines.CompletableDeferred

/**
 * Fake em memória de [RemotePlaylistSource] para testes JVM.
 *
 * Os gates (CompletableDeferred) permitem segurar respostas em voo e
 * testar de forma determinística a troca de conta e o descarte de
 * respostas atrasadas (leitura e escrita).
 */
class FakeRemotePlaylistSource : RemotePlaylistSource {

    var playlistsResult: ApiResult<List<Playlist>> = ApiResult.Success(emptyList())

    var detailResult: ApiResult<RemotePlaylistDetail> = ApiResult.Success(
        RemotePlaylistDetail(
            playlist = Playlist(id = "detail", name = "Detalhe", createdAt = 0L),
            tracks = emptyList()
        )
    )

    var createResult: ApiResult<Playlist> = ApiResult.Success(
        Playlist(id = "created", name = "Criada", createdAt = 0L, isRemote = true)
    )

    var renameResult: ApiResult<Playlist> = ApiResult.Success(
        Playlist(id = "renamed", name = "Renomeada", createdAt = 0L, isRemote = true)
    )

    var deleteResult: ApiResult<Unit> = ApiResult.Success(Unit)

    var playlistsGate: CompletableDeferred<Unit>? = null

    var detailGate: CompletableDeferred<Unit>? = null

    var createGate: CompletableDeferred<Unit>? = null

    var renameGate: CompletableDeferred<Unit>? = null

    var deleteGate: CompletableDeferred<Unit>? = null

    var getPlaylistsCalls = 0
        private set

    var getPlaylistDetailCalls = 0
        private set

    var createPlaylistCalls = 0
        private set

    var renamePlaylistCalls = 0
        private set

    var deletePlaylistCalls = 0
        private set

    var lastDetailPlaylistId: String? = null
        private set

    var lastCreateName: String? = null
        private set

    var lastRenameId: String? = null
        private set

    var lastRenameName: String? = null
        private set

    var lastDeleteId: String? = null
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

    override suspend fun createPlaylist(name: String): ApiResult<Playlist> {
        createPlaylistCalls++
        lastCreateName = name
        createGate?.await()
        return createResult
    }

    override suspend fun renamePlaylist(id: String, newName: String): ApiResult<Playlist> {
        renamePlaylistCalls++
        lastRenameId = id
        lastRenameName = newName
        renameGate?.await()
        return renameResult
    }

    override suspend fun deletePlaylist(id: String): ApiResult<Unit> {
        deletePlaylistCalls++
        lastDeleteId = id
        deleteGate?.await()
        return deleteResult
    }
}