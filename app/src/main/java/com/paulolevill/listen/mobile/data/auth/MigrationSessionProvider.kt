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
     * Inicia uma sessão de execução vinculada à conta informada.
     *
     * Captura o snapshot de [AuthSession] uma única vez; a sessão emitirá
     * contextos de operação independentes, todos derivados deste snapshot.
     * Rejeita ausência de sessão, usuário-alvo divergente e nonce inválido.
     */
    fun createExecutionSession(targetUserId: String): MigrationExecutionSession {
        if (targetUserId.isBlank()) {
            throw MigrationAuthException(MigrationAuthFailure.TARGET_USER_MISMATCH)
        }

        val snapshot = AuthSession.captureSnapshot(nowMillis())
            ?: throw MigrationAuthException(MigrationAuthFailure.NO_SESSION)
        if (snapshot.userId != targetUserId) {
            throw MigrationAuthException(MigrationAuthFailure.TARGET_USER_MISMATCH)
        }

        return MigrationExecutionSession(
            targetUserId = targetUserId,
            executionNonce = nextNonce(),
            snapshot = snapshot,
            provider = this
        )
    }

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

        val nonce = nextNonce()

        return contextFor(
            snapshot = snapshot,
            executionNonce = nonce,
            operationNonce = nonce,
            operationType = operationType,
            localPlaylistId = localPlaylistId
        )
    }

    internal fun nextNonce(): String {
        val nonce = nonceGenerator()
        if (nonce.isBlank()) {
            throw MigrationAuthException(MigrationAuthFailure.INVALID_CONTEXT)
        }
        return nonce
    }

    internal fun contextFor(
        snapshot: AuthSessionSnapshot,
        executionNonce: String,
        operationNonce: String,
        operationType: MigrationOperationType,
        localPlaylistId: String?
    ): MigrationAuthContext = MigrationAuthContext(
        targetUserId = snapshot.userId,
        startedAtUtc = snapshot.capturedAtUtc,
        executionNonce = executionNonce,
        operationNonce = operationNonce,
        operationType = operationType,
        localPlaylistId = localPlaylistId,
        snapshot = snapshot,
        owner = owner
    )

    internal fun currentTimeMillis(): Long = nowMillis()

    internal fun snapshotFailure(
        snapshot: AuthSessionSnapshot,
        nowMillis: Long
    ): MigrationAuthFailure? {
        if (nowMillis < snapshot.capturedAtUtc) {
            return MigrationAuthFailure.INVALID_CONTEXT
        }
        if (nowMillis - snapshot.capturedAtUtc > contextTtlMillis) {
            return MigrationAuthFailure.CONTEXT_EXPIRED
        }
        if (!AuthSession.isSnapshotCurrent(snapshot, nowMillis)) {
            return MigrationAuthFailure.SESSION_CHANGED
        }
        return null
    }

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
            context.operationNonce.isBlank() ||
            context.localPlaylistId?.isBlank() == true
        ) {
            return MigrationAuthFailure.INVALID_CONTEXT
        }
        return snapshotFailure(context.snapshot, nowMillis)
    }

    companion object {
        const val DEFAULT_CONTEXT_TTL_MILLIS = 5 * 60 * 1000L
    }
}
