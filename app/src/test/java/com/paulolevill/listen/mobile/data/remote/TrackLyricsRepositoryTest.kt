package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.TrackLyricsResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

class TrackLyricsRepositoryTest {

    @Test
    fun getLyrics_returnsSyncedLyricsWithTimestamps() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "found":true,
                      "synced":true,
                      "lines":[
                        {"timeSeconds":12.34,"text":"Primeira linha"},
                        {"timeSeconds":70.5,"text":"Segunda linha"}
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.start()

        try {
            val repository = TrackLyricsRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getLyrics(
                title = "Lose Yourself",
                artist = "Eminem",
                durationSeconds = 326
            )

            assertTrue(result is ApiResult.Success)
            val lyrics = (result as ApiResult.Success).data
            assertTrue(lyrics.found)
            assertTrue(lyrics.synced)
            assertEquals(2, lyrics.lines.size)
            assertEquals(12.34, lyrics.lines.first().timeSeconds!!, 0.0001)
            assertEquals("Primeira linha", lyrics.lines.first().text)
            assertEquals(70.5, lyrics.lines.last().timeSeconds!!, 0.0001)

            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/api/catalog/lyrics", request.requestUrl!!.encodedPath)
            assertEquals("Lose Yourself", request.requestUrl!!.queryParameter("title"))
            assertEquals("Eminem", request.requestUrl!!.queryParameter("artist"))
            assertEquals("326", request.requestUrl!!.queryParameter("durationSeconds"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getLyrics_returnsPlainLyricsWithNullTimeSeconds() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "found":true,
                      "synced":false,
                      "lines":[
                        {"timeSeconds":null,"text":"Linha um"},
                        {"timeSeconds":null,"text":"Linha dois"}
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.start()

        try {
            val repository = TrackLyricsRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getLyrics("Song", "Artist")

            assertTrue(result is ApiResult.Success)
            val lyrics = (result as ApiResult.Success).data
            assertTrue(lyrics.found)
            assertFalse(lyrics.synced)
            assertEquals(2, lyrics.lines.size)
            assertNull(lyrics.lines.first().timeSeconds)
            assertEquals("Linha um", lyrics.lines.first().text)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getLyrics_returnsNotFoundWithEmptyLines() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"found":false,"synced":false,"lines":[]}""")
        )
        server.start()

        try {
            val repository = TrackLyricsRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getLyrics("Song", "Artist")

            assertTrue(result is ApiResult.Success)
            val lyrics = (result as ApiResult.Success).data
            assertFalse(lyrics.found)
            assertFalse(lyrics.synced)
            assertTrue(lyrics.lines.isEmpty())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getLyrics_encodesSpacesAndAccentsInParameters() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"found":false,"synced":false,"lines":[]}""")
        )
        server.start()

        try {
            val repository = TrackLyricsRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getLyrics("Coração de Aço", "João Pedro")

            assertTrue(result is ApiResult.Success)
            val request = server.takeRequest()
            val query = request.requestUrl!!.encodedQuery!!

            assertFalse(query.contains(" "))
            assertFalse(query.contains("ç"))
            assertFalse(query.contains("ã"))
            assertTrue(query.contains("%C3%A7"))
            assertTrue(query.contains("%C3%A3"))

            val decodedQuery = URLDecoder.decode(query, "UTF-8")
            assertTrue(decodedQuery.contains("title=Coração de Aço"))
            assertTrue(decodedQuery.contains("artist=João Pedro"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getLyrics_omitsDurationSecondsWhenNull() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"found":false,"synced":false,"lines":[]}""")
        )
        server.start()

        try {
            val repository = TrackLyricsRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getLyrics(title = "Song", artist = "Artist")

            assertTrue(result is ApiResult.Success)
            val request = server.takeRequest()
            val query = request.requestUrl!!.encodedQuery!!

            assertNull(request.requestUrl!!.queryParameter("durationSeconds"))
            assertFalse(query.contains("durationSeconds"))
            assertEquals("Song", request.requestUrl!!.queryParameter("title"))
            assertEquals("Artist", request.requestUrl!!.queryParameter("artist"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getLyrics_returnsHttpError500() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500))
        server.start()

        try {
            val repository = TrackLyricsRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getLyrics("Song", "Artist")

            assertTrue(result is ApiResult.HttpError)
            assertEquals(500, (result as ApiResult.HttpError).code)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getLyrics_returnsHttpError400() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(400))
        server.start()

        try {
            val repository = TrackLyricsRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getLyrics("Song", "Artist")

            assertTrue(result is ApiResult.HttpError)
            assertEquals(400, (result as ApiResult.HttpError).code)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getLyrics_returnsTimeoutWhenServerDoesNotRespondInTime() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"found":false,"synced":false,"lines":[]}""")
                .setBodyDelay(2, TimeUnit.SECONDS)
        )
        server.start()

        try {
            val shortTimeoutClient = OkHttpClient.Builder()
                .readTimeout(200, TimeUnit.MILLISECONDS)
                .connectTimeout(200, TimeUnit.MILLISECONDS)
                .writeTimeout(200, TimeUnit.MILLISECONDS)
                .build()

            val json = Json { ignoreUnknownKeys = true }
            val api = Retrofit.Builder()
                .baseUrl(server.url("/"))
                .client(shortTimeoutClient)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(ListenApi::class.java)

            val repository = TrackLyricsRepository(api)

            val result = repository.getLyrics("Song", "Artist")

            assertTrue(result is ApiResult.Timeout)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getLyrics_returnsInvalidResponseForMalformedJson() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"found":""")
        )
        server.start()

        try {
            val repository = TrackLyricsRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getLyrics("Song", "Artist")

            assertTrue(result is ApiResult.InvalidResponse)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getLyrics_returnsNetworkErrorWhenConnectionFails() = runTest {
        val server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString()
        server.shutdown()

        val repository = TrackLyricsRepository(ApiClient.createApi(baseUrl))

        val result = repository.getLyrics("Song", "Artist")

        assertTrue(result is ApiResult.NetworkError)
    }

    @Test
    fun getLyrics_propagatesCancellationException() = runBlocking {
        val baseApi = ApiClient.createApi("http://127.0.0.1:1/")
        val cancellingApi = object : ListenApi by baseApi {
            override suspend fun getLyrics(
                title: String,
                artist: String,
                durationSeconds: Int?
            ): TrackLyricsResponse {
                throw CancellationException("cancelled lyrics")
            }
        }
        val repository = TrackLyricsRepository(cancellingApi)

        try {
            repository.getLyrics("Song", "Artist")
            fail("Expected CancellationException to be thrown")
        } catch (e: CancellationException) {
            assertEquals("cancelled lyrics", e.message)
        }
    }
}
