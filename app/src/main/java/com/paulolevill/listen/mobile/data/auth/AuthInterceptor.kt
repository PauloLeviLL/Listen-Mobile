package com.paulolevill.listen.mobile.data.auth

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Anexa o header "Authorization: Bearer <token>" quando há sessão
 * válida em [AuthSession]. Sem sessão, a requisição segue anônima —
 * usuário deslogado usa o app normalmente (decisão D4).
 */
class AuthInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        if (chain.request().header("Authorization") != null) {
            return chain.proceed(chain.request())
        }
        val token = AuthSession.currentTokenOrNull()
            ?: return chain.proceed(chain.request())

        val request = chain.request().newBuilder()
            .header("Authorization", "Bearer $token")
            .build()

        return chain.proceed(request)
    }
}