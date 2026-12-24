package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.PlaybackResolveRequest
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackResolutionRepositoryTest {

    @Test
    fun resolvePlaybackPostsIdentityAndMetadataWithoutCatalogStreamUrl() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"provider":"youtube","externalId":"video-1","available":true,"modality":"YOUTUBE EMBED","embedVideoId":"dQw4w9WgXcQ"}"""
            )
        )
        server.start()

        try {
            val repository = PlaybackResolutionRepository(
                ApiClient.createApi(server.url("/").toString())
            )
            val result = repository.resolvePlayback(
                PlaybackResolveRequest(
                    provider = "youtube",
                    externalId = "video-1",
                    title = "Título",
                    artist = "Artista",
                    album = "Álbum",
                    durationSeconds = 180.0
                )
            )

            assertTrue(result is ApiResult.Success)
            val response = (result as ApiResult.Success).data
            assertEquals("YOUTUBE EMBED", response.modality)
            assertEquals("dQw4w9WgXcQ", response.embedVideoId)

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/playback/resolve", request.path)
            val body = request.body.readUtf8()
            assertTrue(body.contains("\"provider\":\"youtube\""))
            assertTrue(body.contains("\"externalId\":\"video-1\""))
            assertTrue(body.contains("\"title\":\"Título\""))
            assertFalse(body.contains("legacy-catalog-stream"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun resolvePlaybackMapsHttpError() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(503))
        server.start()

        try {
            val repository = PlaybackResolutionRepository(
                ApiClient.createApi(server.url("/").toString())
            )
            val result = repository.resolvePlayback(PlaybackResolveRequest("youtube", "video-1"))

            assertTrue(result is ApiResult.HttpError)
            assertEquals(503, (result as ApiResult.HttpError).code)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun resolvePlaybackMapsNetworkError() = runTest {
        val server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString()
        server.shutdown()

        val repository = PlaybackResolutionRepository(ApiClient.createApi(baseUrl))
        val result = repository.resolvePlayback(PlaybackResolveRequest("youtube", "video-1"))

        assertTrue(result is ApiResult.NetworkError)
    }
}
