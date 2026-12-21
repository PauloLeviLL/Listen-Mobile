package com.paulolevill.listen.mobile.data.remote

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogHomeRepositoryTest {

    private val filledTracksJson =
        """
        [
          {"provider":"youtube","externalId":"t1","title":"Song A","artist":"Artist A","album":"","durationSeconds":200,"artworkUrl":"https://img/t1.jpg","streamUrl":"https://host/stream/t1","trackNumber":null},
          {"provider":"youtube","externalId":"t2","title":"Song B","artist":"Artist B","album":"","durationSeconds":180,"artworkUrl":"https://img/t2.jpg","streamUrl":"https://host/stream/t2","trackNumber":null}
        ]
        """.trimIndent()

    @Test
    fun getTrending_returnsFilledList() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody(filledTracksJson))
        server.start()

        try {
            val repository = CatalogHomeRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getTrending()

            assertTrue(result is ApiResult.Success)
            val tracks = (result as ApiResult.Success).data
            assertEquals(2, tracks.size)
            assertEquals("t1", tracks.first().externalId)
            assertEquals("youtube", tracks.first().provider)
            assertEquals("Song A", tracks.first().title)
            assertEquals("Artist A", tracks.first().artist)
            assertEquals(200, tracks.first().durationSeconds)
            assertEquals("Song B", tracks.last().title)

            val request = server.takeRequest()
            assertEquals("/api/catalog/trending", request.path)
            assertEquals("GET", request.method)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getTrending_returnsEmptyList() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.start()

        try {
            val repository = CatalogHomeRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getTrending()

            assertTrue(result is ApiResult.Success)
            assertTrue((result as ApiResult.Success).data.isEmpty())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getTrending_returnsHttpError500() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500))
        server.start()

        try {
            val repository = CatalogHomeRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getTrending()

            assertTrue(result is ApiResult.HttpError)
            assertEquals(500, (result as ApiResult.HttpError).code)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getTrending_returnsInvalidResponseForMalformedJson() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("{bad json"))
        server.start()

        try {
            val repository = CatalogHomeRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getTrending()

            assertTrue(result is ApiResult.InvalidResponse)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getTrending_returnsNetworkError() = runTest {
        val server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString()
        server.shutdown()

        val repository = CatalogHomeRepository(ApiClient.createApi(baseUrl))

        val result = repository.getTrending()

        assertTrue(result is ApiResult.NetworkError)
    }
}
