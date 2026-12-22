package com.paulolevill.listen.mobile.data.remote

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()

    /**
     * [message] descreve a falha HTTP de forma genérica;
     * [apiMessage] contém o corpo { "message": "..." } da Listen-Api
     * quando presente (decisão D3), para exibição direta ao usuário.
     */
    data class HttpError(
        val code: Int,
        val message: String?,
        val apiMessage: String? = null
    ) : ApiResult<Nothing>()
    data class NetworkError(val message: String?) : ApiResult<Nothing>()
    data class Timeout(val message: String?) : ApiResult<Nothing>()
    data class InvalidResponse(val message: String?) : ApiResult<Nothing>()
}
