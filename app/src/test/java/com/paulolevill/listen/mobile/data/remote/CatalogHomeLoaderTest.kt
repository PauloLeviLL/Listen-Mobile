package com.paulolevill.listen.mobile.data.remote

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogHomeLoaderTest {

    private val tracksJson =
        """[{"provider":"youtube","externalId":"t1","title":"Song A","artist":"Artist A","album":"","durationSeconds":200,"artworkUrl":"","streamUrl":"https://host/stream/t1","trackNumber":null}]"""

    @Test
    fun loadHomeTrendingUiState_mapsSuccessToMappedTracks() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody(tracksJson))
        server.start()

        try {
            val repository = CatalogHomeRepository(ApiClient.createApi(server.url("/").toString()))

            val state = repository.loadHomeTrendingUiState()

            assertTrue(state is HomeTrendingUiState.Success)
            val success = state as HomeTrendingUiState.Success
            assertEquals(1, success.tracks.size)
            assertEquals("t1", success.tracks.first().id)
            assertEquals("Song A", success.tracks.first().title)
            // Uma única chamada ao loader gera exatamente uma requisição (sem duplicação interna).
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadHomeTrendingUiState_mapsEmptyResponseToEmpty() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.start()

        try {
            val repository = CatalogHomeRepository(ApiClient.createApi(server.url("/").toString()))

            val state = repository.loadHomeTrendingUiState()

            assertTrue(state is HomeTrendingUiState.Empty)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadHomeTrendingUiState_mapsHttpErrorToError() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500))
        server.start()

        try {
            val repository = CatalogHomeRepository(ApiClient.createApi(server.url("/").toString()))

            val state = repository.loadHomeTrendingUiState()

            assertTrue(state is HomeTrendingUiState.Error)
            assertTrue((state as HomeTrendingUiState.Error).message.isNotBlank())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun loadHomeTrendingUiState_retrySucceedsAfterError() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(200).setBody(tracksJson))
        server.start()

        try {
            val repository = CatalogHomeRepository(ApiClient.createApi(server.url("/").toString()))

            val first = repository.loadHomeTrendingUiState()
            assertTrue(first is HomeTrendingUiState.Error)

            val second = repository.loadHomeTrendingUiState()
            assertTrue(second is HomeTrendingUiState.Success)

            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }
}
