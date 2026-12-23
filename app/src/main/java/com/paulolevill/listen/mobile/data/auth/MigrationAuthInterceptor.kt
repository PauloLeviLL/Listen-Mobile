package com.paulolevill.listen.mobile.data.auth

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Interceptor exclusivo das requisições de migração.
 *
 * Fail-closed: exige [MigrationAuthContext] via `@Tag`, consulta o gate
 * imediatamente antes do envio e só prossegue depois de aplicar a credencial
 * original do snapshot. Nunca usa [AuthSession], [AuthInterceptor] ou outro
 * fallback de credencial global.
 */
class MigrationAuthInterceptor(
    private val gate: MigrationSessionGate
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val context = request.tag(MigrationAuthContext::class.java)
            ?: throw MigrationAuthException(MigrationAuthFailure.MISSING_CONTEXT)

        val authorization = gate.authorize(context)
        val authorizedRequest = authorization.applyTo(request)

        return chain.proceed(authorizedRequest)
    }
}
