package com.paulolevill.listen.mobile.data.auth

/** Operações remotas que podem receber autorização isolada de migração. */
enum class MigrationOperationType {
    FETCH_PLAYLISTS,
    GET_PLAYLIST_DETAIL,
    CREATE_PLAYLIST,
    UPDATE_PLAYLIST,
    DELETE_PLAYLIST
}

/**
 * Contexto imutável de autorização de uma operação específica de migração.
 *
 * Vincula a operação a um snapshot real de [AuthSession] e a um usuário-alvo.
 * A classe não é `data class` para evitar `copy`/`componentN` acidentais e não
 * inclui o token em `equals`, `hashCode` ou `toString`.
 *
 * O construtor é `internal`: consumidores públicos não podem forjar um
 * contexto ou trocar a identidade/credencial de uma operação em andamento.
 */
class MigrationAuthContext internal constructor(
    val targetUserId: String,
    val startedAtUtc: Long,
    val executionNonce: String,
    val operationType: MigrationOperationType,
    val localPlaylistId: String?,
    val snapshot: AuthSessionSnapshot,
    internal val owner: Any,
    val operationNonce: String = executionNonce
) {

    init {
        require(targetUserId.isNotBlank()) {
            "Contexto de migração sem usuário-alvo."
        }
        require(targetUserId == snapshot.userId) {
            "Usuário-alvo não corresponde ao snapshot de sessão."
        }
        require(startedAtUtc >= 0L) {
            "Contexto de migração com instante inicial inválido."
        }
        require(startedAtUtc == snapshot.capturedAtUtc) {
            "Contexto de migração deve usar o instante do snapshot."
        }
        require(executionNonce.isNotBlank()) {
            "Contexto de migração sem identificador único de execução."
        }
        require(operationNonce.isNotBlank()) {
            "Contexto de migração sem identificador único de operação."
        }
        require(localPlaylistId == null || localPlaylistId.isNotBlank()) {
            "Contexto de migração com playlist local inválida."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MigrationAuthContext) return false
        return owner === other.owner &&
            targetUserId == other.targetUserId &&
            startedAtUtc == other.startedAtUtc &&
            executionNonce == other.executionNonce &&
            operationNonce == other.operationNonce &&
            operationType == other.operationType &&
            localPlaylistId == other.localPlaylistId &&
            snapshot.userId == other.snapshot.userId &&
            snapshot.sessionGeneration == other.snapshot.sessionGeneration &&
            snapshot.configEpoch == other.snapshot.configEpoch &&
            snapshot.capturedAtUtc == other.snapshot.capturedAtUtc &&
            snapshot.expiresAtUtc == other.snapshot.expiresAtUtc
    }

    override fun hashCode(): Int {
        var result = System.identityHashCode(owner)
        result = 31 * result + targetUserId.hashCode()
        result = 31 * result + startedAtUtc.hashCode()
        result = 31 * result + executionNonce.hashCode()
        result = 31 * result + operationNonce.hashCode()
        result = 31 * result + operationType.hashCode()
        result = 31 * result + (localPlaylistId?.hashCode() ?: 0)
        result = 31 * result + snapshot.userId.hashCode()
        result = 31 * result + snapshot.sessionGeneration.hashCode()
        result = 31 * result + snapshot.configEpoch.hashCode()
        result = 31 * result + snapshot.capturedAtUtc.hashCode()
        result = 31 * result + snapshot.expiresAtUtc.hashCode()
        return result
    }

    override fun toString(): String =
        "MigrationAuthContext(operationType=$operationType, " +
            "targetUserId=$targetUserId, " +
            "localPlaylistId=$localPlaylistId, " +
            "startedAtUtc=$startedAtUtc, " +
            "executionNonce=$executionNonce, " +
            "operationNonce=$operationNonce, " +
            "sessionGeneration=${snapshot.sessionGeneration}, " +
            "configEpoch=${snapshot.configEpoch})"
}
