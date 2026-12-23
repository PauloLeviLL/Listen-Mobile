package com.paulolevill.listen.mobile.data.auth

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse

/**
 * Resultado de uma tentativa de autenticação.
 *
 * [Success] indica autenticação válida. [SessionPersistence] distingue
 * explicitamente uma sessão persistida de forma durável de uma sessão
 * que existe apenas em memória porque a persistência falhou, mas a
 * sessão anterior teve invalidação confirmada.
 *
 * [RequestFailure] preserva os erros atuais de [ApiResult].
 * [PersistenceFailure] ocorre quando não foi possível confirmar a
 * persistência da nova sessão nem invalidar a sessão anterior; nesse
 * caso nenhuma nova sessão deve ser publicada.
 */
sealed interface AuthResult {

    data class Success(
        val user: UserProfileResponse,
        val persistence: SessionPersistence
    ) : AuthResult

    data class RequestFailure(
        val error: ApiResult<Nothing>
    ) : AuthResult

    data object PersistenceFailure : AuthResult
}

enum class SessionPersistence {
    PERSISTED,
    MEMORY_ONLY
}
