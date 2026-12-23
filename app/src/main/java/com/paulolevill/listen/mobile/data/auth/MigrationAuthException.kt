package com.paulolevill.listen.mobile.data.auth

import java.io.IOException

/** Motivos explícitos e fail-closed de rejeição da autenticação de migração. */
enum class MigrationAuthFailure {
    NO_SESSION,
    TARGET_USER_MISMATCH,
    INVALID_CONTEXT,
    CONTEXT_EXPIRED,
    SESSION_CHANGED,
    MISSING_CONTEXT,
    CONTEXT_ALREADY_USED,
    AUTHORIZATION_ALREADY_USED
}

/**
 * Falha de autorização de uma operação de migração.
 *
 * A mensagem é fixa por motivo e nunca inclui token, header ou qualquer
 * credencial. Herda de [IOException] para que o OkHttp/Retrofit trate a
 * rejeição como falha de transporte fail-closed, sem prosseguir a requisição.
 */
class MigrationAuthException(
    val failure: MigrationAuthFailure
) : IOException(messageFor(failure))

private fun messageFor(failure: MigrationAuthFailure): String = when (failure) {
    MigrationAuthFailure.NO_SESSION ->
        "Nenhuma sessão autenticada válida para a migração."

    MigrationAuthFailure.TARGET_USER_MISMATCH ->
        "Sessão autenticada não pertence ao usuário alvo da migração."

    MigrationAuthFailure.INVALID_CONTEXT ->
        "Contexto de autenticação de migração inválido."

    MigrationAuthFailure.CONTEXT_EXPIRED ->
        "Contexto de autenticação de migração expirado."

    MigrationAuthFailure.SESSION_CHANGED ->
        "Sessão autenticada alterada ou expirada desde a captura."

    MigrationAuthFailure.MISSING_CONTEXT ->
        "Requisição de migração sem contexto de autenticação."

    MigrationAuthFailure.CONTEXT_ALREADY_USED ->
        "Contexto de autenticação de migração já utilizado."

    MigrationAuthFailure.AUTHORIZATION_ALREADY_USED ->
        "Autorização de despacho de migração já utilizada."
}
