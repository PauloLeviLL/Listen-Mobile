package com.paulolevill.listen.mobile.data.auth

import java.util.concurrent.ConcurrentHashMap

/**
 * Sessão de execução da migração vinculada a um único snapshot de sessão.
 *
 * O snapshot é capturado uma única vez pelo [MigrationSessionProvider] no
 * início da execução e permanece imutável durante toda a sessão. Cada contexto
 * emitido por [createContext] recebe:
 * - a mesma identidade de execução ([executionNonce]);
 * - uma identidade própria de operação ([MigrationAuthContext.operationNonce]);
 * - o mesmo [AuthSessionSnapshot] original.
 *
 * A autorização de cada despacho continua sendo individual e de uso único no
 * [MigrationSessionGate]. Esta sessão não renova o snapshot e não mantém locks
 * durante operações de rede.
 */
class MigrationExecutionSession internal constructor(
    val targetUserId: String,
    private val executionNonce: String,
    private val snapshot: AuthSessionSnapshot,
    private val provider: MigrationSessionProvider
) {

    private val issuedOperationNonces: MutableSet<String> =
        ConcurrentHashMap.newKeySet()

    /**
     * Emite um contexto novo para uma operação HTTP da mesma execução.
     *
     * Rejeita quando o snapshot original não é mais válido (logout, troca de
     * sessão/conta ou expiração) e quando o identificador da operação é
     * inválido ou repetido. A validade é conferida novamente pelo gate
     * imediatamente antes de cada despacho.
     */
    fun createContext(
        operationType: MigrationOperationType,
        localPlaylistId: String? = null
    ): MigrationAuthContext {
        if (localPlaylistId != null && localPlaylistId.isBlank()) {
            throw MigrationAuthException(MigrationAuthFailure.INVALID_CONTEXT)
        }

        val failure = provider.snapshotFailure(
            snapshot = snapshot,
            nowMillis = provider.currentTimeMillis()
        )
        if (failure != null) {
            throw MigrationAuthException(failure)
        }

        val operationNonce = provider.nextNonce()
        if (!issuedOperationNonces.add(operationNonce)) {
            throw MigrationAuthException(MigrationAuthFailure.INVALID_CONTEXT)
        }

        return provider.contextFor(
            snapshot = snapshot,
            executionNonce = executionNonce,
            operationNonce = operationNonce,
            operationType = operationType,
            localPlaylistId = localPlaylistId
        )
    }

    override fun toString(): String =
        "MigrationExecutionSession(targetUserId=$targetUserId, " +
            "executionNonce=$executionNonce, " +
            "sessionGeneration=${snapshot.sessionGeneration}, " +
            "capturedAtUtc=${snapshot.capturedAtUtc})"
}
