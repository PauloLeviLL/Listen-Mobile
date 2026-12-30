package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

class CatalogSearchStreamHttpException(
    val code: Int,
    message: String = "HTTP $code"
) : IOException(message)

class CatalogSearchRepository(
    private val api: ListenApi = ApiClient.api,
    private val httpClient: OkHttpClient = ApiClient.okHttpClient,
    private val baseUrl: String = ApiClient.normalizedBaseUrl(),
    private val json: Json = ApiClient.json
) {

    suspend fun searchOverview(query: String): ApiResult<CatalogSearchOverviewResponse> {
        return ApiClient.safeApiCall { api.searchOverview(query) }
    }

    fun searchStream(query: String): Flow<CatalogSearchStreamEvent> = flow {
        val url = (baseUrl + "api/catalog/search/stream").toHttpUrl()
            .newBuilder()
            .addQueryParameter("q", query)
            .build()

        val request = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .get()
            .build()

        val call = httpClient.newCall(request)
        val completionHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                call.cancel()
            }
        }

        val parser = CatalogSearchStreamParser(json)
        var receivedDone = false

        try {
            val response = try {
                call.execute()
            } catch (e: IOException) {
                if (call.isCanceled()) {
                    throw CancellationException("Search stream cancelled", e)
                }
                throw e
            }

            response.use { resp ->
                if (!resp.isSuccessful) {
                    throw CatalogSearchStreamHttpException(resp.code)
                }
                val body = resp.body ?: throw IOException("Empty SSE response body")
                val source = body.source()

                while (true) {
                    val line = try {
                        source.readUtf8Line()
                    } catch (e: IOException) {
                        if (call.isCanceled()) {
                            throw CancellationException("Search stream cancelled", e)
                        }
                        if (receivedDone) {
                            break
                        }
                        throw e
                    }

                    if (line == null) {
                        if (!receivedDone) {
                            val trailing = parser.finish()
                            if (trailing != null) {
                                if (trailing is CatalogSearchStreamEvent.Done) {
                                    receivedDone = true
                                }
                                emit(trailing)
                            }
                        }
                        break
                    }

                    val event = parser.feedLine(line) ?: continue
                    if (receivedDone) {
                        // Server may keep the stream open until persistTask finishes;
                        // drain until EOF without accepting post-done category events.
                        continue
                    }

                    if (event is CatalogSearchStreamEvent.Done) {
                        receivedDone = true
                    }
                    emit(event)
                }
            }
        } finally {
            completionHandle?.dispose()
        }
    }.flowOn(Dispatchers.IO)
}
