package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.MigrationAuthContext
import com.paulolevill.listen.mobile.data.auth.MigrationAuthException
import com.paulolevill.listen.mobile.data.auth.MigrationAuthFailure
import com.paulolevill.listen.mobile.data.auth.MigrationOperationType
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistDetailResponse
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistSummaryResponse

/**
 * Camada de domínio da comunicação remota de migração.
 *
 * Valida parâmetros locais e o tipo de operação do contexto antes de delegar
 * uma única chamada à [MigrationRemotePlaylistSource]. Não executa retries,
 * não oculta falhas de rede/autenticação e preserva resultados ambíguos.
 */
class MigrationRemotePlaylistRepository(
    private val source: MigrationRemotePlaylistSource
) {

    suspend fun getPlaylists(
        context: MigrationAuthContext
    ): MigrationRemotePlaylistResult<List<MigrationPlaylistSummaryResponse>> {
        if (context.operationType != MigrationOperationType.FETCH_PLAYLISTS) {
            return invalidContext()
        }
        return source.getPlaylists(context)
    }

    suspend fun getPlaylistDetail(
        context: MigrationAuthContext,
        playlistId: String
    ): MigrationRemotePlaylistResult<MigrationPlaylistDetailResponse> {
        if (context.operationType != MigrationOperationType.GET_PLAYLIST_DETAIL) {
            return invalidContext()
        }
        if (playlistId.isBlank()) {
            return MigrationRemotePlaylistResult.InvalidInput(
                "Identificador de playlist inválido."
            )
        }
        return source.getPlaylistDetail(context, playlistId)
    }

    suspend fun createPlaylist(
        context: MigrationAuthContext,
        name: String
    ): MigrationRemotePlaylistResult<MigrationPlaylistSummaryResponse> {
        if (context.operationType != MigrationOperationType.CREATE_PLAYLIST) {
            return invalidContext()
        }
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) {
            return MigrationRemotePlaylistResult.InvalidInput(
                "Informe um nome para a playlist."
            )
        }
        return source.createPlaylist(context, trimmedName)
    }

    private fun invalidContext(): MigrationRemotePlaylistResult.AuthRejected {
        val error = MigrationAuthException(MigrationAuthFailure.INVALID_CONTEXT)
        return MigrationRemotePlaylistResult.AuthRejected(
            failure = error.failure,
            message = error.message
        )
    }
}
