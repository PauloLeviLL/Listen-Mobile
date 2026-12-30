package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.BuildConfig
import com.paulolevill.listen.mobile.data.auth.AuthInterceptor
import com.paulolevill.listen.mobile.data.auth.SessionExpiredInterceptor
import com.paulolevill.listen.mobile.data.remote.dto.HealthResponse
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

object ApiClient {

    private const val DEFAULT_TIMEOUT_SECONDS = 30L

    internal val json = Json {
        ignoreUnknownKeys = true
    }

    internal val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor())
            .addInterceptor(SessionExpiredInterceptor())
            .connectTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    internal fun normalizedBaseUrl(baseUrl: String = BuildConfig.LISTEN_API_BASE_URL): String =
        if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"

    val api: ListenApi by lazy {
        createApi(BuildConfig.LISTEN_API_BASE_URL)
    }

    val recommendationsApi: TrackRecommendationsApi by lazy {
        createRecommendationsApi(BuildConfig.LISTEN_API_BASE_URL)
    }

    val homeApi: HomeApi by lazy {
        createHomeApi(BuildConfig.LISTEN_API_BASE_URL)
    }

    fun createApi(baseUrl: String): ListenApi =
        createRetrofit(baseUrl).create(ListenApi::class.java)

    fun createHomeApi(baseUrl: String): HomeApi =
        createRetrofit(baseUrl).create(HomeApi::class.java)

    fun createRecommendationsApi(baseUrl: String): TrackRecommendationsApi =
        createRetrofit(baseUrl).create(TrackRecommendationsApi::class.java)

    private fun createRetrofit(baseUrl: String): Retrofit {
        val normalizedBaseUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"

        return Retrofit.Builder()
            .baseUrl(normalizedBaseUrl)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    suspend fun checkHealth(api: ListenApi = this.api): ApiResult<HealthResponse> {
        return safeApiCall { api.getHealth() }
    }

    suspend fun <T> safeApiCall(call: suspend () -> T): ApiResult<T> {
        return try {
            ApiResult.Success(call())
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            ApiResult.HttpError(
                code = e.code(),
                message = e.message(),
                apiMessage = extractApiMessage(e)
            )
        } catch (e: SocketTimeoutException) {
            ApiResult.Timeout(message = e.message)
        } catch (e: SerializationException) {
            ApiResult.InvalidResponse(message = e.message)
        } catch (e: IOException) {
            ApiResult.NetworkError(message = e.message)
        }
    }

    /**
     * Extrai o campo "message" do corpo { "message": "..." } que a
     * Listen-Api retorna em erros de autenticação e validação (D3).
     * Retorna null quando o corpo está ausente ou não é o formato esperado.
     */
    private fun extractApiMessage(e: HttpException): String? = try {
        val body = e.response()?.errorBody()?.string()

        val element = body?.let { json.parseToJsonElement(it) } as? JsonObject

        element?.get("message")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: element?.get("detail")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: element?.get("title")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}
