package com.paulolevill.listen.mobile.data.playlist

/**
 * Resultado das operações de escrita de playlist (Fase C3).
 *
 * - [Success]: operação concluída; [playlist] é o estado atualizado
 *   (create/rename) para a interface refletir sem recarregar a lista.
 * - [Deleted]: exclusão remota concluída. A exclusão não carrega um
 *   [Playlist] porque a interface já conhece o id que pediu para excluir
 *   e o coordinator não deve inventar dados para o payload.
 * - [Error]: falha HTTP/rede/timeout; [message] pronta para exibição
 *   (mesmas mensagens de falha usadas na leitura).
 * - [Discarded]: o contexto de conta mudou durante a requisição (logout
 *   ou troca de conta). A operação pode ter sido concluída no servidor,
 *   mas a interface não deve agir sobre o resultado — a próxima carga
 *   remota é a fonte de verdade.
 */
sealed interface PlaylistWriteResult {

    data class Success(val playlist: Playlist) : PlaylistWriteResult

    data object Deleted : PlaylistWriteResult

    data class Error(val message: String) : PlaylistWriteResult

    data object Discarded : PlaylistWriteResult
}