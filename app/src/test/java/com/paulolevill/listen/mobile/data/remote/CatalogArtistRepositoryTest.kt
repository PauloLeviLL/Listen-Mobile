package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.ArtistProfileResponse
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogArtistRepositoryTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun getArtistProfile_returnsSuccessWithCompleteProfile() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "name":"Eminem",
                      "subtitle":"Artista",
                      "bannerUrl":"https://img/banner.jpg",
                      "avatarUrl":"https://img/avatar.jpg",
                      "topTracks":[{"provider":"youtube","externalId":"t1","title":"Lose Yourself","artist":"Eminem","album":"8 Mile","durationSeconds":326,"artworkUrl":"https://img/t1.jpg","streamUrl":"https://host/stream/t1","trackNumber":1}],
                      "albums":[{"id":"alb1","title":"The Eminem Show","artist":"Eminem","artworkUrl":"https://img/alb1.jpg","trackCount":20,"tracks":[],"sourceProvider":"deezer","sourceAlbumId":"103248","tracksLoaded":false}],
                      "singles":[{"provider":"youtube","externalId":"s1","title":"Houdini","artist":"Eminem","album":"","durationSeconds":227,"artworkUrl":"https://img/s1.jpg","streamUrl":"https://host/stream/s1","trackNumber":null}],
                      "libraryTracks":[{"provider":"youtube","externalId":"l1","title":"Mockingbird","artist":"Eminem","album":"Encore","durationSeconds":250,"artworkUrl":"https://img/l1.jpg","streamUrl":"https://host/stream/l1","trackNumber":16}],
                      "relatedArtists":[{"id":"related-dr-dre","name":"Dr. Dre","subtitle":"Artista","avatarUrl":"https://img/dre.jpg"}]
                    }
                    """.trimIndent()
                )
        )
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getArtistProfile("Eminem")

            assertTrue(result is ApiResult.Success)
            val profile = (result as ApiResult.Success).data
            assertEquals("Eminem", profile.name)
            assertEquals("Artista", profile.subtitle)
            assertEquals("https://img/banner.jpg", profile.bannerUrl)
            assertEquals("https://img/avatar.jpg", profile.avatarUrl)
            assertEquals(1, profile.topTracks.size)
            assertEquals("t1", profile.topTracks.first().externalId)
            assertEquals(1, profile.albums.size)
            assertEquals("alb1", profile.albums.first().id)
            assertFalse(profile.albums.first().tracksLoaded)
            assertEquals(1, profile.singles.size)
            assertEquals("s1", profile.singles.first().externalId)
            assertEquals(1, profile.libraryTracks.size)
            assertEquals("l1", profile.libraryTracks.first().externalId)
            assertEquals(1, profile.relatedArtists.size)
            assertEquals("Dr. Dre", profile.relatedArtists.first().name)

            val request = server.takeRequest()
            assertEquals("/api/catalog/artist/Eminem", request.path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getArtistProfile_returnsSuccessWithEmptyListsAndEmptyOptionalFields() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "name":"Unknown Artist",
                      "subtitle":"",
                      "bannerUrl":"",
                      "avatarUrl":"",
                      "topTracks":[],
                      "albums":[],
                      "singles":[],
                      "libraryTracks":[],
                      "relatedArtists":[]
                    }
                    """.trimIndent()
                )
        )
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getArtistProfile("Unknown Artist")

            assertTrue(result is ApiResult.Success)
            val profile = (result as ApiResult.Success).data
            assertEquals("Unknown Artist", profile.name)
            assertEquals("", profile.subtitle)
            assertEquals("", profile.bannerUrl)
            assertEquals("", profile.avatarUrl)
            assertTrue(profile.topTracks.isEmpty())
            assertTrue(profile.albums.isEmpty())
            assertTrue(profile.singles.isEmpty())
            assertTrue(profile.libraryTracks.isEmpty())
            assertTrue(profile.relatedArtists.isEmpty())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getArtistAlbums_returnsSuccessWithResults() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    [
                      {"id":"alb1","title":"The Eminem Show","artist":"Eminem","artworkUrl":"https://img/alb1.jpg","trackCount":20,"tracks":[],"sourceProvider":"deezer","sourceAlbumId":"103248","tracksLoaded":false},
                      {"id":"alb2","title":"Recovery","artist":"Eminem","artworkUrl":"https://img/alb2.jpg","trackCount":17,"tracks":[],"sourceProvider":"deezer","sourceAlbumId":"103249","tracksLoaded":false}
                    ]
                    """.trimIndent()
                )
        )
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getArtistAlbums("Eminem")

            assertTrue(result is ApiResult.Success)
            val albums = (result as ApiResult.Success).data
            assertEquals(2, albums.size)
            assertEquals("alb1", albums[0].id)
            assertEquals("Recovery", albums[1].title)
            assertFalse(albums[0].tracksLoaded)
            assertFalse(albums[1].tracksLoaded)
            assertEquals("deezer", albums[0].sourceProvider)
            assertEquals("103248", albums[0].sourceAlbumId)

            val request = server.takeRequest()
            assertEquals("/api/catalog/artist/Eminem/albums", request.path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getArtistAlbums_returnsSuccessWithEmptyList() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getArtistAlbums("Unknown Artist")

            assertTrue(result is ApiResult.Success)
            val albums = (result as ApiResult.Success).data
            assertTrue(albums.isEmpty())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getArtistAlbums_parsesTracksLoadedFalseAndNullOptionals() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    [
                      {"id":"alb1","title":"Infinite EP","artist":"Eminem","artworkUrl":"","trackCount":0,"tracks":[],"sourceProvider":null,"sourceAlbumId":null,"tracksLoaded":false}
                    ]
                    """.trimIndent()
                )
        )
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getArtistAlbums("Eminem")

            assertTrue(result is ApiResult.Success)
            val album = (result as ApiResult.Success).data.single()
            assertFalse(album.tracksLoaded)
            assertNull(album.sourceProvider)
            assertNull(album.sourceAlbumId)
            assertTrue(album.tracks.isEmpty())
            assertEquals(0, album.trackCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getArtistProfile_returnsHttpError() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500))
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getArtistProfile("Eminem")

            assertTrue(result is ApiResult.HttpError)
            assertEquals(500, (result as ApiResult.HttpError).code)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getArtistAlbums_returnsHttpError() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(502))
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getArtistAlbums("Eminem")

            assertTrue(result is ApiResult.HttpError)
            assertEquals(502, (result as ApiResult.HttpError).code)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getArtistProfile_returnsInvalidResponseForMalformedJson() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("{bad json"))
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getArtistProfile("Eminem")

            assertTrue(result is ApiResult.InvalidResponse)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getArtistAlbums_returnsInvalidResponseForMalformedJson() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("[not-json]"))
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getArtistAlbums("Eminem")

            assertTrue(result is ApiResult.InvalidResponse)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getArtistProfile_encodesSpacesAndAccentsInPath() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"name":"João Pedro","subtitle":"","bannerUrl":"","avatarUrl":"","topTracks":[],"albums":[],"singles":[],"libraryTracks":[],"relatedArtists":[]}"""
                )
        )
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getArtistProfile("João Pedro")

            assertTrue(result is ApiResult.Success)
            val request = server.takeRequest()
            assertEquals("/api/catalog/artist/Jo%C3%A3o%20Pedro", request.path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getArtistAlbums_encodesSpacesAndAccentsInPath() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.start()

        try {
            val repository = CatalogArtistRepository(ApiClient.createApi(server.url("/").toString()))

            val result = repository.getArtistAlbums("João Pedro")

            assertTrue(result is ApiResult.Success)
            val request = server.takeRequest()
            assertEquals("/api/catalog/artist/Jo%C3%A3o%20Pedro/albums", request.path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getArtistProfile_parsesProfileWithNullOptionalTrackFields() {
        val payload = json.decodeFromString(
            ArtistProfileResponse.serializer(),
            """
            {
              "name":"Eminem",
              "subtitle":"Artista",
              "bannerUrl":"",
              "avatarUrl":"",
              "topTracks":[{"provider":"youtube","externalId":"t1","title":"Song","artist":"Eminem","album":"","durationSeconds":120,"artworkUrl":"","streamUrl":"https://host/stream/t1","trackNumber":null}],
              "albums":[{"id":"alb1","title":"Infinite","artist":"Eminem","artworkUrl":"","trackCount":0,"tracks":[],"sourceProvider":null,"sourceAlbumId":null,"tracksLoaded":false}],
              "singles":[],
              "libraryTracks":[],
              "relatedArtists":[{"id":"r1","name":"D12","subtitle":"Artista","avatarUrl":""}]
            }
            """.trimIndent()
        )

        assertEquals("Eminem", payload.name)
        assertNull(payload.topTracks.first().trackNumber)
        assertFalse(payload.albums.first().tracksLoaded)
        assertNull(payload.albums.first().sourceProvider)
        assertNull(payload.albums.first().sourceAlbumId)
        assertEquals("D12", payload.relatedArtists.first().name)
    }
}
