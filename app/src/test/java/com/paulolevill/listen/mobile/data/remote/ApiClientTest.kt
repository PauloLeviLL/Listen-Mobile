package com.paulolevill.listen.mobile.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

class ApiClientTest {

    private lateinit var server: MockWebServer
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun checkHealth_returnsSuccess_whenApiRespondsOk() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"status":"ok"}""")
        )

        val api = ApiClient.createApi(server.url("/").toString())
        val result = ApiClient.checkHealth(api)

        assertTrue(result is ApiResult.Success)
        val success = result as ApiResult.Success
        assertEquals("ok", success.data.status)

        val request = server.takeRequest()
        assertEquals("/health", request.path)
        assertEquals("GET", request.method)
    }

    @Test
    fun checkHealth_returnsHttpError_whenApiRespondsNon2xx() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setBody("internal error")
        )

        val api = ApiClient.createApi(server.url("/").toString())
        val result = ApiClient.checkHealth(api)

        assertTrue(result is ApiResult.HttpError)
        val error = result as ApiResult.HttpError
        assertEquals(500, error.code)
    }

    @Test
    fun checkHealth_returnsInvalidResponse_whenBodyIsMalformed() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"status":""")
        )

        val api = ApiClient.createApi(server.url("/").toString())
        val result = ApiClient.checkHealth(api)

        assertTrue(result is ApiResult.InvalidResponse)
    }

    @Test
    fun checkHealth_returnsTimeout_whenServerDoesNotRespondInTime() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"status":"ok"}""")
                .setBodyDelay(2, TimeUnit.SECONDS)
        )

        val shortTimeoutClient = OkHttpClient.Builder()
            .readTimeout(200, TimeUnit.MILLISECONDS)
            .connectTimeout(200, TimeUnit.MILLISECONDS)
            .writeTimeout(200, TimeUnit.MILLISECONDS)
            .build()

        val api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(shortTimeoutClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ListenApi::class.java)

        val result = ApiClient.checkHealth(api)

        assertTrue(result is ApiResult.Timeout)
    }

    @Test
    fun checkHealth_returnsNetworkError_whenConnectionFails() = runBlocking {
        server.shutdown()

        val api = ApiClient.createApi(server.url("/").toString())
        val result = ApiClient.checkHealth(api)

        assertTrue(result is ApiResult.NetworkError)
    }

    @Test
    fun checkHealth_rethrowsCancellationException() = runBlocking {
        val cancellingApi = object : ListenApi {
            override suspend fun getHealth(): com.paulolevill.listen.mobile.data.remote.dto.HealthResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun searchOverview(query: String): com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun getArtistProfile(name: String): com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun getArtistAlbums(name: String): List<com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse> {
                throw CancellationException("cancelled")
            }

            override suspend fun getAlbumTracks(provider: String, albumId: String, artist: String, album: String): com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse {
                throw CancellationException("cancelled")
            }

            override suspend fun getTrending(): List<com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack> {
                throw CancellationException("cancelled")
            }
        }

        try {
            ApiClient.checkHealth(cancellingApi)
            throw AssertionError("Expected CancellationException to be thrown")
        } catch (e: CancellationException) {
            assertEquals("cancelled", e.message)
        }
    }
}
