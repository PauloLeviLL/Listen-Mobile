package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.remote.ApiResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Camada de coordenação de playlists.
 *
 * C1: delegação fina à fonte local.
 * C2: coordena fonte local e remota conforme a autenticação —
 *  - Deslogado: exclusivamente [LocalPlaylistSource] (experiência atual).
 *  - Logado: exclusivamente [RemotePlaylistSource] da conta atual, com
 *    espelho de capas ([PlaylistCoverStore]) namespaced por userId.
 *
 * Isolamento por conta: a identidade do usuário é guardada em
 * [currentUserId] e toda publicação remota carrega uma [generation] de
 * requisição — respostas atrasadas de outra conta (ou de contexto
 * anterior) são descartadas. O armazenamento persistente de capas nunca
 * é apagado em login/logout.
 *
 * Escritas (create/rename/cover/visibility) permanecem delegadas à
 * fonte local nesta fase; escritas remotas pertencem à C3.
 */
class PlaylistCoordinator(
    private val localSource: LocalPlaylistSource,
    private val remoteSource: RemotePlaylistSource,
    private val coverStore: PlaylistCoverStore,
    private val authState: StateFlow<AuthUiState>
) {

    private val _listState = MutableStateFlow<PlaylistListUiState>(PlaylistListUiState.Idle)
    val listState: StateFlow<PlaylistListUiState> = _listState.asStateFlow()

    private val _detailState = MutableStateFlow<PlaylistDetailUiState>(PlaylistDetailUiState.Idle)
    val detailState: StateFlow<PlaylistDetailUiState> = _detailState.asStateFlow()

    @Volatile
    private var currentUserId: String? = null

    @Volatile
    private var listFetchGeneration = 0

    // Operações locais (C1) preservadas: escritas seguem locais até a C3.

    fun getPlaylists(): List<Playlist> = localSource.getPlaylists()

    fun createPlaylist(name: String): Playlist = localSource.createPlaylist(name)

    fun renamePlaylist(id: String, newName: String): Playlist? =
        localSource.renamePlaylist(id, newName)

    fun updateCover(id: String, coverId: String?): Playlist? =
        localSource.updateCover(id, coverId)

    fun updateVisibility(id: String, isPublic: Boolean): Playlist? =
        localSource.updateVisibility(id, isPublic)

    /**
     * Reage a mudanças de autenticação. Chamada pela UI dentro de
     * escopo com ciclo de vida da tela (LaunchedEffect): a troca de
     * estado cancela a coroutine anterior, descartando buscas em voo.
     */
    suspend fun onAuthStateChanged(state: AuthUiState) {
        when (state) {
            is AuthUiState.LoggedIn -> {
                val userId = state.user.id

                // Mesmo usuário: mantém o estado já carregado.
                if (userId == currentUserId) return

                currentUserId = userId
                resetDetail()
                fetchRemoteList(userId)
            }

            AuthUiState.LoggedOut -> {
                currentUserId = null
                listFetchGeneration++
                resetDetail()
                publishLocalList()
            }

            // Estado transitório do startup (restore ainda não concluído).
            AuthUiState.Unknown -> Unit
        }
    }

    /** Repete a carga para o contexto de autenticação atual. */
    suspend fun retry() {
        when (val state = authState.value) {
            is AuthUiState.LoggedIn -> fetchRemoteList(state.user.id)
            AuthUiState.LoggedOut -> publishLocalList()
            AuthUiState.Unknown -> Unit
        }
    }

    /** Carrega o detalhe (faixas verdadeiras) de uma playlist remota. */
    suspend fun loadDetail(playlistId: String) {
        val userId = currentUserId

        if (userId == null) {
            _detailState.value = PlaylistDetailUiState.Idle
            return
        }

        _detailState.value = PlaylistDetailUiState.Loading

        val result = remoteSource.getPlaylistDetail(playlistId)

        // Conta mudou durante a requisição: descarta a resposta.
        if (currentUserId != userId) return

        _detailState.value = when (result) {
            is ApiResult.Success ->
                PlaylistDetailUiState.Success(result.data.tracks)

            is ApiResult.HttpError -> PlaylistDetailUiState.Error(
                result.apiMessage ?: "Não foi possível carregar as faixas da playlist."
            )

            is ApiResult.NetworkError -> PlaylistDetailUiState.Error(
                "Sem conexão com a internet. Verifique sua conexão e tente novamente."
            )

            is ApiResult.Timeout -> PlaylistDetailUiState.Error(
                "A conexão demorou demais. Tente novamente."
            )

            is ApiResult.InvalidResponse -> PlaylistDetailUiState.Error(
                "Resposta inválida do servidor."
            )
        }
    }

    fun resetDetail() {
        _detailState.value = PlaylistDetailUiState.Idle
    }

    private suspend fun fetchRemoteList(userId: String) {
        val generation = ++listFetchGeneration
        _listState.value = PlaylistListUiState.Loading

        val result = remoteSource.getPlaylists()

        // Resposta atrasada: requisição cancelada ou contexto de conta
        // mudou desde o início da busca. Nunca publica.
        if (generation != listFetchGeneration || currentUserId != userId) return

        _listState.value = when (result) {
            is ApiResult.Success -> {
                val playlists = result.data.map { applyCoverMirror(it, userId) }

                if (playlists.isEmpty()) {
                    PlaylistListUiState.Empty
                } else {
                    PlaylistListUiState.Success(playlists)
                }
            }

            is ApiResult.HttpError -> PlaylistListUiState.Error(
                result.apiMessage ?: "Não foi possível carregar suas playlists."
            )

            is ApiResult.NetworkError -> PlaylistListUiState.Error(
                "Sem conexão com a internet. Verifique sua conexão e tente novamente."
            )

            is ApiResult.Timeout -> PlaylistListUiState.Error(
                "A conexão demorou demais. Tente novamente."
            )

            is ApiResult.InvalidResponse -> PlaylistListUiState.Error(
                "Resposta inválida do servidor."
            )
        }
    }

    private fun publishLocalList() {
        val playlists = localSource.getPlaylists()

        _listState.value = if (playlists.isEmpty()) {
            PlaylistListUiState.Empty
        } else {
            PlaylistListUiState.Success(playlists)
        }
    }

    /**
     * Prioridade de capa: coverId do espelho da conta atual (prioridade)
     * > coverUrl já mapeado do DTO remoto (fallback) > capa padrão da UI
     * (quando ambos ausentes).
     */
    private fun applyCoverMirror(playlist: Playlist, userId: String): Playlist {
        val mirroredCoverId = coverStore.getCoverId(userId, playlist.id)
            ?: return playlist

        return playlist.copy(coverId = mirroredCoverId)
    }
}