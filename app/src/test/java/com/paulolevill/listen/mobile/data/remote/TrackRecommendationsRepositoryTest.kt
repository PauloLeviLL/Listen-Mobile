package com.paulolevill.listen.mobile.data.remote

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackRecommendationsRepositoryTest {

    @Test
    fun requestUsesPlayedTrackIdentifiersExcludeAndSessionWithoutSearchQuery() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "seed": {
                    "provider": "youtube",
                    "externalId": "seed-id",
                    "title": "Faixa semente",
                    "artist": "Artista semente",
                    "durationSeconds": 180
                  },
                  "recommendations": [
                    {
                      "provider": "youtube",
                      "externalId": "rec-1",
                      "title": "Recomendada 1",
                      "artist": "Artista 1",
                      "durationSeconds": 200
                    }
                  ],
                  "count": 1,
                  "hasMore": true,
                  "source": "listenbrainz-lb-radio",
                  "reason": "",
                  "sessionId": "11111111-1111-4111-8111-111111111111",
                  "hasCandidatesToProcess": true,
                  "temporarilyUnavailable": true,
                  "campoDesconhecido": "ignorado"
                }
                """.trimIndent()
            )
        )
        server.start()
        try {
            val repository = TrackRecommendationsRepository(
                ApiClient.createRecommendationsApi(server.url("/").toString())
            )

            val result = repository.getTrackRecommendations(
                provider = "youtube",
                externalId = "seed-id",
                limit = 20,
                exclude = listOf("youtube::seed-id", "youtube::old-track"),
                sessionId = "11111111-1111-4111-8111-111111111111"
            )

            assertTrue(result is ApiResult.Success)
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            val url = request.requestUrl
            assertEquals("/api/recommendations/track", url?.encodedPath)
            assertEquals("youtube", url?.queryParameter("provider"))
            assertEquals("seed-id", url?.queryParameter("externalId"))
            assertEquals("20", url?.queryParameter("limit"))
            assertEquals(
                "youtube::seed-id,youtube::old-track",
                url?.queryParameter("exclude")
            )
            assertEquals(
                "11111111-1111-4111-8111-111111111111",
                url?.queryParameter("sessionId")
            )
            assertNull(url?.queryParameter("q"))
            assertNull(url?.queryParameter("query"))
            assertNull(url?.queryParameter("search"))

            val data = (result as ApiResult.Success).data
            assertEquals("youtube", data.seed.provider)
            assertEquals("seed-id", data.seed.externalId)
            assertEquals(1, data.recommendations.size)
            assertEquals("rec-1", data.recommendations.single().externalId)
            assertEquals("11111111-1111-4111-8111-111111111111", data.sessionId)
            assertTrue(data.hasMore)
            assertTrue(data.hasCandidatesToProcess)
            assertTrue(data.temporarilyUnavailable)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun emptyExcludeIsOmittedAndHttpFailureIsMappedToApiResult() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(503).setBody(
                """{"message":"A descoberta está temporariamente indisponível."}"""
            )
        )
        server.start()
        try {
            val repository = TrackRecommendationsRepository(
                ApiClient.createRecommendationsApi(server.url("/").toString())
            )

            val result = repository.getTrackRecommendations(
                provider = "youtube",
                externalId = "seed-id",
                limit = 10,
                exclude = emptyList(),
                sessionId = null
            )

            assertTrue(result is ApiResult.HttpError)
            val error = result as ApiResult.HttpError
            assertEquals(503, error.code)
            assertEquals("A descoberta está temporariamente indisponível.", error.apiMessage)

            val url = server.takeRequest().requestUrl
            assertNull(url?.queryParameter("exclude"))
            assertNull(url?.queryParameter("sessionId"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun incompatibleJsonDtoIsMappedToInvalidResponse() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"unexpected":"shape"}""")
        )
        server.start()
        try {
            val repository = TrackRecommendationsRepository(
                ApiClient.createRecommendationsApi(server.url("/").toString())
            )

            val result = repository.getTrackRecommendations(
                provider = "youtube",
                externalId = "seed-id",
                limit = 10,
                exclude = emptyList(),
                sessionId = null
            )

            assertTrue(result is ApiResult.InvalidResponse)
        } finally {
            server.shutdown()
        }
    }
}
