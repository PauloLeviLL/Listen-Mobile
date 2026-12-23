package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.BuildConfig
import com.paulolevill.listen.mobile.data.auth.MigrationAuthInterceptor
import com.paulolevill.listen.mobile.data.auth.MigrationSessionGate
import com.paulolevill.listen.mobile.data.auth.MigrationSessionProvider
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Cliente HTTP dedicado exclusivamente às operações de migração.
 *
 * Possui instâncias próprias de OkHttp e Retrofit, com apenas
 * [MigrationAuthInterceptor]. Não compartilha interceptores de autenticação
 * com [ApiClient], não registra `Authenticator` e desabilita retry de conexão
 * para não repetir um POST de migração.
 */
class MigrationApiClient private constructor(
    val okHttpClient: OkHttpClient,
    val retrofit: Retrofit
) {

    fun <T> createApi(service: Class<T>): T = retrofit.create(service)

    companion object {

        private const val DEFAULT_TIMEOUT_SECONDS = 30L

        private val json = Json {
            ignoreUnknownKeys = true
        }

        fun create(
            gate: MigrationSessionGate,
            baseUrl: String = BuildConfig.LISTEN_API_BASE_URL
        ): MigrationApiClient {
            val normalizedBaseUrl = if (baseUrl.endsWith("/")) {
                baseUrl
            } else {
                "$baseUrl/"
            }

            val client = OkHttpClient.Builder()
                .addInterceptor(MigrationAuthInterceptor(gate))
                .authenticator(Authenticator.NONE)
                .retryOnConnectionFailure(false)
                .connectTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()

            val retrofit = Retrofit.Builder()
                .baseUrl(normalizedBaseUrl)
                .client(client)
                .addConverterFactory(
                    json.asConverterFactory("application/json".toMediaType())
                )
                .build()

            return MigrationApiClient(
                okHttpClient = client,
                retrofit = retrofit
            )
        }

        fun create(
            provider: MigrationSessionProvider,
            baseUrl: String = BuildConfig.LISTEN_API_BASE_URL
        ): MigrationApiClient = create(provider.gate, baseUrl)
    }
}
