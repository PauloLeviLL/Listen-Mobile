package com.paulolevill.listen.mobile.data.auth

import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.Request

/**
 * Gate de despacho da migração.
 *
 * Revalida o contexto contra a sessão real imediatamente antes da emissão de
 * uma [DispatchAuthorization] de uso único. Cada contexto só pode produzir
 * uma autorização; a validação adquire o lock da sessão apenas o suficiente
 * para ler/validar o estado, nunca durante rede.
 */
class MigrationSessionGate internal constructor(
    private val provider: MigrationSessionProvider
) {

    private val lock = Any()
    private val usedContexts: MutableSet<MigrationAuthContext> =
        Collections.newSetFromMap(IdentityHashMap())

    fun authorize(context: MigrationAuthContext): DispatchAuthorization {
        synchronized(lock) {
            if (context in usedContexts) {
                throw MigrationAuthException(
                    MigrationAuthFailure.CONTEXT_ALREADY_USED
                )
            }

            val failure = provider.failureFor(
                context = context,
                nowMillis = provider.currentTimeMillis()
            )
            if (failure != null) {
                throw MigrationAuthException(failure)
            }

            usedContexts += context
            return DispatchAuthorization(context.snapshot)
        }
    }
}

/**
 * Autorização de um único envio HTTP.
 *
 * A autorização guarda exclusivamente o snapshot original. Mesmo que a
 * sessão global mude depois da emissão, [applyTo] continua aplicando a
 * credencial original; uma segunda aplicação é sempre rejeitada.
 */
class DispatchAuthorization internal constructor(
    private val snapshot: AuthSessionSnapshot
) {

    private val consumed = AtomicBoolean(false)

    internal fun applyTo(request: Request): Request {
        if (!consumed.compareAndSet(false, true)) {
            throw MigrationAuthException(
                MigrationAuthFailure.AUTHORIZATION_ALREADY_USED
            )
        }
        return snapshot.applyAuthorization(request)
    }

    override fun toString(): String =
        "DispatchAuthorization(userId=${snapshot.userId}, " +
            "sessionGeneration=${snapshot.sessionGeneration}, " +
            "consumed=${consumed.get()})"
}
