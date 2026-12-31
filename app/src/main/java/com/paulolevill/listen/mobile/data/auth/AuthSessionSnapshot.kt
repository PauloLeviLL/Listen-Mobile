package com.paulolevill.listen.mobile.data.auth

import okhttp3.Request

/**
 * Snapshot imutável da sessão autenticada, capturado atomicamente de
 * [AuthSession].
 *
 * O token fica restrito à infraestrutura autorizada: não há getter público,
 * não participa de `toString()` e não é serializado/persistido por este
 * contrato. A aplicação do header só ocorre depois de uma autorização de
 * despacho emitida pelo gate da migração.
 */
class AuthSessionSnapshot internal constructor(
    val userId: String,
    val sessionGeneration: Long,
    val configEpoch: Long,
    val capturedAtUtc: Long,
    val expiresAtUtc: Long,
    private val token: String
) {

    init {
        require(userId.isNotBlank()) {
            "Snapshot de sessão sem usuário autenticado."
        }
        require(sessionGeneration > 0L) {
            "Snapshot de sessão sem geração de sessão."
        }
        require(configEpoch > 0L) {
            "Snapshot de sessão sem época de configuração."
        }
        require(capturedAtUtc >= 0L) {
            "Snapshot de sessão com instante de captura inválido."
        }
        require(expiresAtUtc > capturedAtUtc) {
            "Snapshot de sessão já expirado."
        }
        require(token.isNotBlank()) {
            "Snapshot de sessão sem credencial."
        }
    }

    internal fun matchesToken(candidate: String): Boolean = token == candidate

    internal fun bearerHeaderValue(): String = "$BEARER_PREFIX$token"

    internal fun applyAuthorization(request: Request): Request =
        request.newBuilder()
            .header(AUTHORIZATION_HEADER, "$BEARER_PREFIX$token")
            .build()

    override fun toString(): String =
        "AuthSessionSnapshot(userId=$userId, " +
            "sessionGeneration=$sessionGeneration, " +
            "configEpoch=$configEpoch, " +
            "capturedAtUtc=$capturedAtUtc, " +
            "expiresAtUtc=$expiresAtUtc)"

    private companion object {
        const val AUTHORIZATION_HEADER = "Authorization"
        const val BEARER_PREFIX = "Bearer "
    }
}
