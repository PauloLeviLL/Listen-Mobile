package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.BuildConfig
import com.paulolevill.listen.mobile.data.remote.dto.HealthResponse
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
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

    private val json = Json {
        ignoreUnknownKeys = true
    }

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    val api: ListenApi by lazy {
        createApi(BuildConfig.LISTEN_API_BASE_URL)
    }

    fun createApi(baseUrl: String): ListenApi {
        val normalizedBaseUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"

        return Retrofit.Builder()
            .baseUrl(normalizedBaseUrl)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ListenApi::class.java)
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
            ApiResult.HttpError(code = e.code(), message = e.message())
        } catch (e: SocketTimeoutException) {
            ApiResult.Timeout(message = e.message)
        } catch (e: SerializationException) {
            ApiResult.InvalidResponse(message = e.message)
        } catch (e: IOException) {
            ApiResult.NetworkError(message = e.message)
        }
    }
}
