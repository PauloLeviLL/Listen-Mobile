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
 * Escritas (C3): create/rename/delete/capa ramificam por autenticação —
 * deslogado usa exclusivamente a fonte local; logado usa a API da conta
 * atual com guard de conta, invalidação de buscas em voo e patch
 * idempotente da lista por id. A exclusão local não existe (decisão C1)
 * e a visibilidade permanece local (fora do escopo da C3).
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

    // Leitura local (C1) preservada.

    fun getPlaylists(): List<Playlist> = localSource.getPlaylists()

    // -------------------------------------------------------------------------
    // Escritas (C3): ramificam pela autenticação.
    //
    // - Deslogado: exclusivamente [LocalPlaylistSource] (experiência atual);
    //   a lista é reemitida pelo coordinator, que passa a ser a fonte única
    //   de verdade consumida pela UI.
    // - Logado: [RemotePlaylistSource] da conta atual, com guard de conta
    //   ([isCurrentAccount]), invalidação de buscas em voo (geração) e patch
    //   idempotente da lista por id.
    //
    // A exclusão local não existe (decisão C1) e a interface não a oferece;
    // a visibilidade permanece local (fora do escopo da C3).
    // -------------------------------------------------------------------------

    suspend fun createPlaylist(name: String): PlaylistWriteResult {
        val trimmedName = name.trim()

        if (trimmedName.isBlank()) {
            return PlaylistWriteResult.Error("Informe um nome para a playlist.")
        }

        val state = authState.value

        if (state !is AuthUiState.LoggedIn) {
            val playlist = localSource.createPlaylist(trimmedName)
            publishLocalList()
            return PlaylistWriteResult.Success(playlist)
        }

        val userId = state.user.id
        val result = remoteSource.createPlaylist(trimmedName)

        return when {
            !isCurrentAccount(userId) -> PlaylistWriteResult.Discarded

            result is ApiResult.Success -> {
                val playlist = applyCoverMirror(result.data, userId)
                listFetchGeneration++

                if (!patchListOnCreate(playlist)) {
                    // Lista não está em estado patchável (Loading/Error):
                    // recarrega para não prender a UI num estado transitório
                    // e para que a nova playlist apareça.
                    fetchRemoteList(userId)
                }

                PlaylistWriteResult.Success(playlist)
            }

            else -> PlaylistWriteResult.Error(
                writeErrorMessage(result, "Não foi possível criar a playlist.")
            )
        }
    }

    suspend fun renamePlaylist(id: String, newName: String): PlaylistWriteResult {
        val trimmedName = newName.trim()

        if (trimmedName.isBlank()) {
            return PlaylistWriteResult.Error("Informe um nome para a playlist.")
        }

        val state = authState.value

        if (state !is AuthUiState.LoggedIn) {
            val updated = localSource.renamePlaylist(id, trimmedName)

            return if (updated != null) {
                publishLocalList()
                PlaylistWriteResult.Success(updated)
            } else {
                PlaylistWriteResult.Error("Não foi possível renomear a playlist.")
            }
        }

        val userId = state.user.id
        val result = remoteSource.renamePlaylist(id, trimmedName)

        return when {
            !isCurrentAccount(userId) -> PlaylistWriteResult.Discarded

            result is ApiResult.Success -> {
                val playlist = applyCoverMirror(result.data, userId)
                listFetchGeneration++

                if (!patchListOnRename(playlist)) {
                    fetchRemoteList(userId)
                }

                PlaylistWriteResult.Success(playlist)
            }

            else -> PlaylistWriteResult.Error(
                writeErrorMessage(result, "Não foi possível renomear a playlist.")
            )
        }
    }

    suspend fun deletePlaylist(id: String): PlaylistWriteResult {
        val state = authState.value

        if (state !is AuthUiState.LoggedIn) {
            // Exclusão local não existe (decisão C1); a interface só oferece
            // a ação para playlists remotas.
            return PlaylistWriteResult.Discarded
        }

        val userId = state.user.id
        val result = remoteSource.deletePlaylist(id)

        return when {
            !isCurrentAccount(userId) -> PlaylistWriteResult.Discarded

            result is ApiResult.Success -> {
                // Remove o espelho de capa apenas desta conta: a chave é
                // namespaced por "userId:playlistId".
                coverStore.setCoverId(userId, id, null)
                listFetchGeneration++

                if (!patchListOnDelete(id)) {
                    fetchRemoteList(userId)
                }

                resetDetail()

                PlaylistWriteResult.Deleted
            }

            else -> PlaylistWriteResult.Error(
                writeErrorMessage(result, "Não foi possível excluir a playlist.")
            )
        }
    }

    /**
     * Escolha de capa. Sem operação remota (a C3 não altera a API):
     * - Logado: grava no [PlaylistCoverStore] namespaced pela conta atual e
     *   aplica o patch no item da lista, preservando o `coverUrl` remoto
     *   como fallback (prioridade: espelho > coverUrl > padrão).
     * - Deslogado: [LocalPlaylistSource], exatamente como antes.
     *
     * Retorna null quando a playlist não está na lista atual (mesma
     * semântica do repositório local); no ramo logado o espelho continua
     * gravado para a próxima carga.
     */
    fun updateCover(id: String, coverId: String?): Playlist? {
        val state = authState.value

        if (state !is AuthUiState.LoggedIn) {
            return localSource.updateCover(id, coverId)
        }

        val userId = state.user.id
        coverStore.setCoverId(userId, id, coverId)

        val current = _listState.value as? PlaylistListUiState.Success ?: return null
        val updated = current.playlists
            .firstOrNull { it.id == id }
            ?.copy(coverId = coverId)
            ?: return null

        _listState.value = PlaylistListUiState.Success(
            current.playlists.map { if (it.id == id) updated else it }
        )

        return updated
    }

    /**
     * Atualiza uma playlist remota na lista após upload ou remoção bem-sucedida
     * da capa personalizada na API (`PUT/DELETE /api/playlists/{id}/cover`).
     */
    fun applyRemoteCoverUpdate(
        playlistId: String,
        customCoverUrl: String?,
        coverUrl: String?,
        updatedAtUtc: String? = null
    ): Playlist? {
        val state = authState.value as? AuthUiState.LoggedIn ?: return null
        if (!isCurrentAccount(state.user.id)) return null

        val current = _listState.value as? PlaylistListUiState.Success ?: return null
        val parsedUpdatedAt = updatedAtUtc
            ?.takeIf { it.isNotBlank() }
            ?.let { PlaylistMapper.parseTimestampToEpochMillis(it) }

        val updated = current.playlists
            .firstOrNull { it.id == playlistId }
            ?.let { existing ->
                val resolvedCustom = customCoverUrl?.trim()?.takeIf { it.isNotEmpty() }
                val resolvedCover = resolvedCustom ?: coverUrl?.trim()?.takeIf { it.isNotEmpty() }
                existing.copy(
                    coverId = null,
                    customCoverUrl = resolvedCustom,
                    coverUrl = resolvedCover,
                    updatedAtUtc = parsedUpdatedAt ?: existing.updatedAtUtc
                )
            } ?: return null

        coverStore.setCoverId(state.user.id, playlistId, null)
        _listState.value = PlaylistListUiState.Success(
            current.playlists.map { if (it.id == playlistId) updated else it }
        )

        return updated
    }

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

    /**
     * Atualiza a biblioteca depois de uma migração concluída, desde que a
     * mesma sessão autenticada continue ativa. A referência da sessão é
     * revalidada também após a resposta remota para descartar resultados de
     * uma sessão anterior da mesma conta.
     */
    internal suspend fun refreshAfterMigration(
        session: AuthUiState.LoggedIn
    ) {
        val userId = session.user.id
        if (userId.isBlank() ||
            authState.value !== session ||
            currentUserId != userId
        ) {
            return
        }

        fetchRemoteList(userId, expectedSession = session)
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

    private suspend fun fetchRemoteList(
        userId: String,
        expectedSession: AuthUiState.LoggedIn? = null
    ) {
        if (expectedSession != null &&
            (authState.value !== expectedSession || currentUserId != userId)
        ) {
            return
        }

        val generation = ++listFetchGeneration
        _listState.value = PlaylistListUiState.Loading

        val result = remoteSource.getPlaylists()

        // Resposta atrasada: requisição cancelada ou contexto de conta
        // mudou desde o início da busca. Nunca publica.
        if (generation != listFetchGeneration ||
            currentUserId != userId ||
            (expectedSession != null && authState.value !== expectedSession)
        ) {
            return
        }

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

    /**
     * Guard de escrita em voo: a requisição saiu para [userId] e o contexto
     * atual (este coordinator e o fluxo de autenticação) continua sendo a
     * mesma conta. Qualquer mudança (logout, troca de conta, startup ainda
     * não resolvido) invalida o resultado.
     */
    private fun isCurrentAccount(userId: String): Boolean {
        val state = authState.value

        return currentUserId == userId &&
            state is AuthUiState.LoggedIn &&
            state.user.id == userId
    }

    /**
     * Patch idempotente por id: insere quando ausente, substitui quando
     * presente. Retorna false quando a lista não está em estado patchável
     * (Idle/Loading/Error) — nesse caso quem chama deve recarregar em vez
     * de deixar a UI presa num estado transitório.
     */
    private fun patchListOnCreate(playlist: Playlist): Boolean {
        val playlists = when (val current = _listState.value) {
            is PlaylistListUiState.Success -> current.playlists
            PlaylistListUiState.Empty -> emptyList()
            else -> return false
        }

        val updated = if (playlists.any { it.id == playlist.id }) {
            playlists.map { if (it.id == playlist.id) playlist else it }
        } else {
            playlists + playlist
        }

        _listState.value = PlaylistListUiState.Success(updated)
        return true
    }

    private fun patchListOnRename(playlist: Playlist): Boolean {
        val current = _listState.value as? PlaylistListUiState.Success ?: return false

        _listState.value = PlaylistListUiState.Success(
            current.playlists.map { if (it.id == playlist.id) playlist else it }
        )

        return true
    }

    private fun patchListOnDelete(id: String): Boolean {
        val current = _listState.value as? PlaylistListUiState.Success ?: return false

        val updated = current.playlists.filterNot { it.id == id }

        _listState.value = if (updated.isEmpty()) {
            PlaylistListUiState.Empty
        } else {
            PlaylistListUiState.Success(updated)
        }

        return true
    }

    /**
     * Mapeia falhas de escrita para mensagens ao usuário, reusando as
     * convenções da leitura. [httpFallback] aparece quando a API não
     * devolve mensagem no corpo do erro.
     */
    private fun writeErrorMessage(
        result: ApiResult<*>,
        httpFallback: String
    ): String = when (result) {
        is ApiResult.HttpError -> result.apiMessage ?: httpFallback
        is ApiResult.NetworkError ->
            "Sem conexão com a internet. Verifique sua conexão e tente novamente."
        is ApiResult.Timeout -> "A conexão demorou demais. Tente novamente."
        is ApiResult.InvalidResponse -> "Resposta inválida do servidor."
        // Inalcançável: chamadores só consultam falhas (non-Success).
        is ApiResult.Success -> httpFallback
    }
}
