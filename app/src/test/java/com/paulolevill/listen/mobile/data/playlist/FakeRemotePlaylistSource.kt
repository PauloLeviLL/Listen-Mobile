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

    /** Ordem das operações remotas observadas neste fake. */
    val operationOrder: MutableList<String> = mutableListOf()

    /** Hook opcional chamado no início de cada operação (para checar ordem). */
    var onOperation: ((String) -> Unit)? = null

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

    /** Respostas sequenciais opcionais para createPlaylist; vazio usa [createResult]. */
    val createResultsQueue: ArrayDeque<ApiResult<Playlist>> = ArrayDeque()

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
        recordOperation("getPlaylists")
        playlistsGate?.await()
        return playlistsResult
    }

    override suspend fun getPlaylistDetail(playlistId: String): ApiResult<RemotePlaylistDetail> {
        getPlaylistDetailCalls++
        lastDetailPlaylistId = playlistId
        recordOperation("getPlaylistDetail:$playlistId")
        detailGate?.await()
        return detailResult
    }

    override suspend fun createPlaylist(name: String): ApiResult<Playlist> {
        createPlaylistCalls++
        lastCreateName = name
        recordOperation("createPlaylist:$name")
        createGate?.await()
        return if (createResultsQueue.isNotEmpty()) {
            createResultsQueue.removeFirst()
        } else {
            createResult
        }
    }

    override suspend fun renamePlaylist(id: String, newName: String): ApiResult<Playlist> {
        renamePlaylistCalls++
        lastRenameId = id
        lastRenameName = newName
        recordOperation("renamePlaylist:$id")
        renameGate?.await()
        return renameResult
    }

    override suspend fun deletePlaylist(id: String): ApiResult<Unit> {
        deletePlaylistCalls++
        lastDeleteId = id
        recordOperation("deletePlaylist:$id")
        deleteGate?.await()
        return deleteResult
    }

    private fun recordOperation(operation: String) {
        operationOrder += operation
        onOperation?.invoke(operation)
    }
}