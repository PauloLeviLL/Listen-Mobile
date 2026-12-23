package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.auth.MigrationAuthFailure
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistDetailResponse
import com.paulolevill.listen.mobile.data.remote.dto.MigrationPlaylistSummaryResponse

/** Causa de um resultado [MigrationRemotePlaylistResult.Ambiguous]. */
enum class MigrationAmbiguousCause {
    TIMEOUT,
    CONNECTION_FAILURE,
    SERVER_ERROR,
    INVALID_RESPONSE
}

/**
 * Resultado tipado das operações remotas de migração.
 *
 * Resultados [Ambiguous] representam operações de escrita cujo envio pode ter
 * chegado ao servidor, mas cujo desfecho não pôde ser confirmado. Eles não
 * podem ser tratados como falha segura para retry automático.
 *
 * Nenhum resultado carrega token, header `Authorization` ou contexto de
 * autenticação.
 */
sealed interface MigrationRemotePlaylistResult<out T> {

    /** Resposta HTTP 2xx válida e estrutura obrigatória confirmada. */
    data class Success<T>(
        val data: T
    ) : MigrationRemotePlaylistResult<T>

    /** Parâmetro local inválido; nenhuma requisição foi iniciada. */
    data class InvalidInput(
        val message: String
    ) : MigrationRemotePlaylistResult<Nothing>

    /** HTTP 400 — erro de validação do contrato. */
    data class ValidationError(
        val statusCode: Int,
        val message: String?
    ) : MigrationRemotePlaylistResult<Nothing>

    /** HTTP 401 — credencial rejeitada pelo servidor. */
    data class Unauthorized(
        val statusCode: Int,
        val message: String?
    ) : MigrationRemotePlaylistResult<Nothing>

    /** HTTP 403 — acesso proibido. */
    data class Forbidden(
        val statusCode: Int,
        val message: String?
    ) : MigrationRemotePlaylistResult<Nothing>

    /** HTTP 429 — limitação de requisições. */
    data class RateLimited(
        val statusCode: Int,
        val message: String?
    ) : MigrationRemotePlaylistResult<Nothing>

    /**
     * Timeout em operação de leitura: HTTP 408 ou timeout de transporte.
     *
     * Em escrita, timeout de transporte ou HTTP 408 após tentativa de envio
     * vira [Ambiguous] com causa [MigrationAmbiguousCause.TIMEOUT].
     */
    data class Timeout(
        val statusCode: Int?,
        val message: String?
    ) : MigrationRemotePlaylistResult<Nothing>

    /** HTTP 5xx em operação de leitura. */
    data class ServerError(
        val statusCode: Int,
        val message: String?
    ) : MigrationRemotePlaylistResult<Nothing>

    /** Falha de conexão comprovadamente anterior ao envio. */
    data class ConnectionFailure(
        val message: String?
    ) : MigrationRemotePlaylistResult<Nothing>

    /** Corpo ausente, malformado ou com campos obrigatórios inválidos. */
    data class InvalidResponse(
        val statusCode: Int?,
        val message: String?
    ) : MigrationRemotePlaylistResult<Nothing>

    /** Contexto ausente, inválido, expirado ou rejeitado pelo gate. */
    data class AuthRejected(
        val failure: MigrationAuthFailure,
        val message: String?
    ) : MigrationRemotePlaylistResult<Nothing>

    /** Outros códigos HTTP não classificados pelos contratos acima. */
    data class HttpError(
        val statusCode: Int,
        val message: String?
    ) : MigrationRemotePlaylistResult<Nothing>

    /**
     * Desfecho incerto após tentativa de envio de uma escrita.
     *
     * Preserva o status HTTP quando houve resposta (ex.: 5xx) e a causa que
     * impediu confirmar o resultado. Nunca deve ser convertido em retry seguro.
     */
    data class Ambiguous(
        val cause: MigrationAmbiguousCause,
        val statusCode: Int?,
        val message: String?
    ) : MigrationRemotePlaylistResult<Nothing>
}

/** Tipo de sucesso das operações de resumo (criação e listagem). */
typealias MigrationPlaylistSummaryResult =
    MigrationRemotePlaylistResult<MigrationPlaylistSummaryResponse>

/** Tipo de sucesso da consulta de detalhe. */
typealias MigrationPlaylistDetailResult =
    MigrationRemotePlaylistResult<MigrationPlaylistDetailResponse>
