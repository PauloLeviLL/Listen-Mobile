package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogSearchRepositoryTest {

    @Test
    fun searchOverview_returnsSuccessWithAllLists() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "query":"Eminem",
                      "artists":[{"id":"a1","name":"Eminem","subtitle":"Artista","avatarUrl":"https://img/artist.jpg"}],
                      "albums":[{"id":"alb1","title":"The Eminem Show","artist":"Eminem","artworkUrl":"https://img/album.jpg","trackCount":20,"tracks":[],"sourceProvider":"deezer","sourceAlbumId":"103248","tracksLoaded":false}],
                      "tracks":[{"provider":"youtube","externalId":"EHkozMIXZ8w","title":"The Monster","artist":"Eminem","album":"","durationSeconds":319,"artworkUrl":"https://img/track.jpg","streamUrl":"https://listen-api-y1p6.onrender.com/api/catalog/stream/EHkozMIXZ8w","trackNumber":null}]
                    }
                    """.trimIndent()
                )
        )
        server.start()

        try {
            val api = ApiClient.createApi(server.url("/").toString())
            val repository = CatalogSearchRepository(api)

            val result = repository.searchOverview("Eminem")

            assertTrue(result is ApiResult.Success)
            val data = (result as ApiResult.Success).data
            assertEquals("Eminem", data.query)
            assertEquals(1, data.artists.size)
            assertEquals("a1", data.artists.first().id)
            assertEquals("https://img/artist.jpg", data.artists.first().avatarUrl)
            assertEquals(1, data.albums.size)
            assertEquals("https://img/album.jpg", data.albums.first().artworkUrl)
            assertEquals(false, data.albums.first().tracksLoaded)
            assertEquals("deezer", data.albums.first().sourceProvider)
            assertEquals("103248", data.albums.first().sourceAlbumId)
            assertEquals(1, data.tracks.size)
            assertEquals("youtube", data.tracks.first().provider)
            assertEquals("EHkozMIXZ8w", data.tracks.first().externalId)
            assertEquals("https://img/track.jpg", data.tracks.first().artworkUrl)

            val request = server.takeRequest()
            assertEquals("/api/catalog/search/overview?q=Eminem", request.path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun searchOverview_returnsSuccessWithEmptyLists() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"query":"x","artists":[],"albums":[],"tracks":[]}"""))
        server.start()
        try {
            val repository = CatalogSearchRepository(ApiClient.createApi(server.url("/").toString()))
            val result = repository.searchOverview("x")
            assertTrue(result is ApiResult.Success)
            val data = (result as ApiResult.Success).data
            assertTrue(data.artists.isEmpty())
            assertTrue(data.albums.isEmpty())
            assertTrue(data.tracks.isEmpty())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun searchOverview_parsesAlbumWithNullOptionalFieldsAndTracksNotLoaded() {
        val json = Json { ignoreUnknownKeys = true }
        val payload = json.decodeFromString(
            CatalogSearchOverviewResponse.serializer(),
            """
            {
              "query":"Eminem",
              "artists":[],
              "albums":[{"id":"alb1","title":"Infinite EP","artist":"Eminem","artworkUrl":"","trackCount":0,"tracks":[],"sourceProvider":null,"sourceAlbumId":null,"tracksLoaded":false}],
              "tracks":[{"provider":"youtube","externalId":"id1","title":"T","artist":"A","album":"","durationSeconds":10,"artworkUrl":"","streamUrl":"https://host/stream/id1","trackNumber":null}]
            }
            """.trimIndent()
        )

        assertEquals(1, payload.albums.size)
        val album = payload.albums.first()
        assertFalse(album.tracksLoaded)
        assertNull(album.sourceProvider)
        assertNull(album.sourceAlbumId)
        assertTrue(album.tracks.isEmpty())
        assertNull(payload.tracks.first().trackNumber)
        assertEquals("", payload.tracks.first().album)
        assertEquals("", album.artworkUrl)
        assertEquals("", payload.tracks.first().artworkUrl)
    }

    @Test
    fun searchOverview_returnsHttpError() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500))
        server.start()
        try {
            val repository = CatalogSearchRepository(ApiClient.createApi(server.url("/").toString()))
            val result = repository.searchOverview("Eminem")
            assertTrue(result is ApiResult.HttpError)
            assertEquals(500, (result as ApiResult.HttpError).code)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun searchOverview_returnsInvalidResponseForMalformedJson() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("{bad json"))
        server.start()
        try {
            val repository = CatalogSearchRepository(ApiClient.createApi(server.url("/").toString()))
            val result = repository.searchOverview("Eminem")
            assertTrue(result is ApiResult.InvalidResponse)
        } finally {
            server.shutdown()
        }
    }
}
