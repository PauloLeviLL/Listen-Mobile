package com.paulolevill.listen.mobile.data.auth

import java.util.UUID

/**
 * Captura snapshots de [AuthSession] e cria contextos de operação de migração
 * vinculados ao usuário autenticado no momento da captura.
 *
 * O provedor é a única origem pública de [MigrationAuthContext]. O gate
 * associado é [gate]; ele revalida o vínculo antes de cada despacho HTTP.
 */
class MigrationSessionProvider(
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val nonceGenerator: () -> String = { UUID.randomUUID().toString() },
    private val contextTtlMillis: Long = DEFAULT_CONTEXT_TTL_MILLIS
) {

    private val owner = Any()

    val gate: MigrationSessionGate = MigrationSessionGate(this)

    init {
        require(contextTtlMillis > 0L) {
            "TTL do contexto de migração deve ser positivo."
        }
    }

    /** Captura atomicamente a sessão autenticada atual, se válida. */
    fun captureSnapshot(): AuthSessionSnapshot? =
        AuthSession.captureSnapshot(nowMillis())

    /**
     * Cria um contexto vinculado a uma operação específica.
     *
     * Rejeita ausência de sessão, usuário-alvo divergente e parâmetros
     * inválidos. O contexto carrega o snapshot original e nunca é atualizado
     * silenciosamente se a sessão mudar depois.
     */
    fun createContext(
        operationType: MigrationOperationType,
        targetUserId: String,
        localPlaylistId: String? = null
    ): MigrationAuthContext {
        if (targetUserId.isBlank()) {
            throw MigrationAuthException(MigrationAuthFailure.TARGET_USER_MISMATCH)
        }
        if (localPlaylistId != null && localPlaylistId.isBlank()) {
            throw MigrationAuthException(MigrationAuthFailure.INVALID_CONTEXT)
        }

        val now = nowMillis()
        val snapshot = AuthSession.captureSnapshot(now)
            ?: throw MigrationAuthException(MigrationAuthFailure.NO_SESSION)

        if (snapshot.userId != targetUserId) {
            throw MigrationAuthException(MigrationAuthFailure.TARGET_USER_MISMATCH)
        }

        val nonce = nonceGenerator()
        if (nonce.isBlank()) {
            throw MigrationAuthException(MigrationAuthFailure.INVALID_CONTEXT)
        }

        return MigrationAuthContext(
            targetUserId = targetUserId,
            startedAtUtc = now,
            executionNonce = nonce,
            operationType = operationType,
            localPlaylistId = localPlaylistId,
            snapshot = snapshot,
            owner = owner
        )
    }

    internal fun currentTimeMillis(): Long = nowMillis()

    internal fun failureFor(
        context: MigrationAuthContext,
        nowMillis: Long
    ): MigrationAuthFailure? {
        if (context.owner !== owner) {
            return MigrationAuthFailure.INVALID_CONTEXT
        }
        if (context.targetUserId != context.snapshot.userId ||
            context.startedAtUtc != context.snapshot.capturedAtUtc ||
            context.executionNonce.isBlank() ||
            context.localPlaylistId?.isBlank() == true
        ) {
            return MigrationAuthFailure.INVALID_CONTEXT
        }
        if (nowMillis < context.startedAtUtc) {
            return MigrationAuthFailure.INVALID_CONTEXT
        }
        if (nowMillis - context.startedAtUtc > contextTtlMillis) {
            return MigrationAuthFailure.CONTEXT_EXPIRED
        }
        if (!AuthSession.isSnapshotCurrent(context.snapshot, nowMillis)) {
            return MigrationAuthFailure.SESSION_CHANGED
        }
        return null
    }

    companion object {
        const val DEFAULT_CONTEXT_TTL_MILLIS = 5 * 60 * 1000L
    }
}
