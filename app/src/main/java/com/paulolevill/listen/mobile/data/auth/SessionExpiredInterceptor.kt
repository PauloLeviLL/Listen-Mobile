package com.paulolevill.listen.mobile.data.auth

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Invalida a sessão quando uma requisição autenticada recebe 401.
 *
 * Só atua quando a requisição levou o header Authorization e o path
 * não tem o prefixo de autenticação (api/auth): um 401 no login é
 * credencial incorreta, não expiração de sessão.
 */
class SessionExpiredInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        val isAuthRoute = request.url.encodedPath.startsWith(AUTH_PATH_PREFIX)

        if (response.code == HTTP_UNAUTHORIZED &&
            !isAuthRoute
        ) {
            val authorization = request.header("Authorization")
            if (authorization != null) {
                AuthSession.invalidate(authorization)
            }
        }

        return response
    }

    companion object {
        private const val HTTP_UNAUTHORIZED = 401
        private const val AUTH_PATH_PREFIX = "/api/auth"
    }
}