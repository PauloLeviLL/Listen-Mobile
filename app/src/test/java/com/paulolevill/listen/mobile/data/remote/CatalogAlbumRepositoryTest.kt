package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class CatalogAlbumRepositoryTest {

    @Test
    fun getAlbumTracks_returnsLoadedTracklist() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "status":"loaded",
                      "expectedTracks":2,
                      "tracks":[
                        {"provider":"youtube","externalId":"t1","title":"Song A","artist":"Eminem","album":"Recovery","durationSeconds":200,"artworkUrl":"https://img/t1.jpg","streamUrl":"https://host/stream/t1","trackNumber":1},
                        {"provider":"youtube","externalId":"t2","title":"Song B","artist":"Eminem","album":"Recovery","durationSeconds":180,"artworkUrl":"https://img/t2.jpg","streamUrl":"https://host/stream/t2","trackNumber":2}
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getAlbumTracks("deezer", "103248", "Eminem", "Recovery")

            assertTrue(result is ApiResult.Success)
            val tracklist = (result as ApiResult.Success).data
            assertEquals("loaded", tracklist.status)
            assertEquals(2, tracklist.expectedTracks)
            assertEquals(2, tracklist.tracks.size)
            assertEquals("t1", tracklist.tracks.first().externalId)
            assertEquals(1, tracklist.tracks.first().trackNumber)

            val request = server.takeRequest()
            assertEquals("/api/catalog/albums/deezer/103248/tracks", request.path!!.substringBefore('?'))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getAlbumTracks_returnsPartialTracklist() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "status":"partial",
                      "expectedTracks":3,
                      "tracks":[
                        {"provider":"youtube","externalId":"t1","title":"Song A","artist":"Eminem","album":"Recovery","durationSeconds":200,"artworkUrl":"","streamUrl":"https://host/stream/t1","trackNumber":1},
                        {"provider":"deezer","externalId":"d2","title":"Song B","artist":"Eminem","album":"Recovery","durationSeconds":180,"artworkUrl":"","streamUrl":"","trackNumber":2}
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getAlbumTracks("deezer", "103248", "Eminem", "Recovery")

            assertTrue(result is ApiResult.Success)
            val tracklist = (result as ApiResult.Success).data
            assertEquals("partial", tracklist.status)
            assertEquals(2, tracklist.tracks.size)
            assertEquals("deezer", tracklist.tracks.last().provider)
            assertEquals("", tracklist.tracks.last().streamUrl)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getAlbumTracks_returnsEmptyTracklist() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"empty","expectedTracks":0,"tracks":[]}""")
        )
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getAlbumTracks("deezer", "103248", "Eminem", "Recovery")

            assertTrue(result is ApiResult.Success)
            val tracklist = (result as ApiResult.Success).data
            assertEquals("empty", tracklist.status)
            assertEquals(0, tracklist.expectedTracks)
            assertTrue(tracklist.tracks.isEmpty())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getAlbumTracks_returnsHttpError400() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(400))
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getAlbumTracks("provedor-invalido", "x", "Eminem", "Recovery")

            assertTrue(result is ApiResult.HttpError)
            assertEquals(400, (result as ApiResult.HttpError).code)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getAlbumTracks_returnsHttpError502() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(502))
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getAlbumTracks("deezer", "103248", "Eminem", "Recovery")

            assertTrue(result is ApiResult.HttpError)
            assertEquals(502, (result as ApiResult.HttpError).code)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getAlbumTracks_returnsHttpError504() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(504))
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getAlbumTracks("deezer", "103248", "Eminem", "Recovery")

            assertTrue(result is ApiResult.HttpError)
            assertEquals(504, (result as ApiResult.HttpError).code)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getAlbumTracks_returnsInvalidResponseForMalformedJson() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("{bad json"))
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getAlbumTracks("deezer", "103248", "Eminem", "Recovery")

            assertTrue(result is ApiResult.InvalidResponse)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getAlbumTracks_returnsNetworkError() = runTest {
        val server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString()
        server.shutdown()

        val repository = CatalogAlbumRepository(ApiClient.createApi(baseUrl))

        val result = repository.getAlbumTracks("deezer", "103248", "Eminem", "Recovery")

        assertTrue(result is ApiResult.NetworkError)
    }

    @Test
    fun getAlbumTracks_encodesArtistAndAlbumWithSpacesAndAccents() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"empty","expectedTracks":0,"tracks":[]}""")
        )
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getAlbumTracks("deezer", "103248", "João Pedro", "Álbum de teste")

            assertTrue(result is ApiResult.Success)
            val request = server.takeRequest()
            val path = request.path!!
            val pathWithoutQuery = path.substringBefore('?')
            val query = path.substringAfter('?', "")

            assertEquals("/api/catalog/albums/deezer/103248/tracks", pathWithoutQuery)

            val decodedQuery = URLDecoder.decode(query, "UTF-8")
            assertTrue(decodedQuery.contains("artist=João Pedro"))
            assertTrue(decodedQuery.contains("album=Álbum de teste"))

            assertFalse(query.contains(" "))
            assertFalse(query.contains("ã"))
            assertTrue(query.contains("%C3%A3"))
            assertTrue(query.contains("%C3%81"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getAlbumTracks_usesSourceProviderAndSourceAlbumIdInPath() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"empty","expectedTracks":0,"tracks":[]}""")
        )
        server.start()

        try {
            val repository = CatalogAlbumRepository(ApiClient.createApi(server.url("/").toString()))

            val album = RecommendedAlbumResponse(
                id = "search-album-youtube-PLxyz123",
                title = "Greatest Hits",
                artist = "Eminem",
                sourceProvider = "youtube-playlist",
                sourceAlbumId = "PLxyz123456789"
            )

            val result = repository.getAlbumTracks(
                provider = album.sourceProvider!!,
                albumId = album.sourceAlbumId!!,
                artist = album.artist,
                album = album.title
            )

            assertTrue(result is ApiResult.Success)
            val request = server.takeRequest()
            assertEquals(
                "/api/catalog/albums/youtube-playlist/PLxyz123456789/tracks",
                request.path!!.substringBefore('?')
            )
        } finally {
            server.shutdown()
        }
    }
}
