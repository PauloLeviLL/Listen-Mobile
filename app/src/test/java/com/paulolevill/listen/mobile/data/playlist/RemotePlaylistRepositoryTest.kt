package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.remote.ApiClient
import com.paulolevill.listen.mobile.data.remote.ApiResult
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

class RemotePlaylistRepositoryTest {

    private lateinit var server: MockWebServer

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
    fun getPlaylists_mapsSummariesToLocalModel() = runTest {
        server.enqueue(
            json(
                200,
                """
                [
                  {
                    "id":"11111111-2222-3333-4444-555555555555",
                    "name":"Favoritas",
                    "description":"Minhas favoritas",
                    "trackCount":3,
                    "coverUrl":"https://img/capa.jpg",
                    "updatedAtUtc":"2026-12-14T14:00:00Z",
                    "unexpected":"value"
                  }
                ]
                """.trimIndent()
            )
        )

        val repository = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        )

        val result = repository.getPlaylists()

        assertTrue(result is ApiResult.Success)
        val playlist = (result as ApiResult.Success).data.single()

        assertEquals("11111111-2222-3333-4444-555555555555", playlist.id)
        assertEquals("Favoritas", playlist.name)
        assertEquals("Minhas favoritas", playlist.description)
        assertEquals(3, playlist.trackCount)
        assertEquals("https://img/capa.jpg", playlist.coverUrl)
        assertNull(playlist.coverId)
        assertEquals(Instant.parse("2026-12-14T14:00:00Z").toEpochMilli(), playlist.createdAt)
        assertEquals(Instant.parse("2026-12-14T14:00:00Z").toEpochMilli(), playlist.updatedAtUtc)
        assertTrue(playlist.isRemote)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/playlists", request.path)
    }

    @Test
    fun getPlaylists_emptyList_mapsToSuccessEmpty() = runTest {
        server.enqueue(json(200, "[]"))

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).getPlaylists()

        assertTrue(result is ApiResult.Success)
        assertTrue((result as ApiResult.Success).data.isEmpty())
    }

    @Test
    fun getPlaylists_httpError_propagatesCodeAndApiMessage() = runTest {
        server.enqueue(
            json(500, """{"message":"Erro interno."}""")
        )

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).getPlaylists()

        assertTrue(result is ApiResult.HttpError)
        val error = result as ApiResult.HttpError
        assertEquals(500, error.code)
        assertEquals("Erro interno.", error.apiMessage)
    }

    @Test
    fun getPlaylists_networkError() = runTest {
        server.shutdown()

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).getPlaylists()

        assertTrue(result is ApiResult.NetworkError)
    }

    @Test
    fun getPlaylists_invalidResponse() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("not-json")
        )

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).getPlaylists()

        assertTrue(result is ApiResult.InvalidResponse)
    }

    @Test
    fun getPlaylistDetail_mapsPlaylistAndTracks() = runTest {
        server.enqueue(json(200, detailJson(firstArtwork = "https://img/a.jpg")))

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).getPlaylistDetail("g1")

        assertTrue(result is ApiResult.Success)
        val detail = (result as ApiResult.Success).data

        assertEquals("g1", detail.playlist.id)
        assertEquals("Favoritas", detail.playlist.name)
        assertEquals(2, detail.playlist.trackCount)
        assertEquals("https://img/a.jpg", detail.playlist.coverUrl)
        assertTrue(detail.playlist.isRemote)
        assertEquals(2, detail.tracks.size)
        assertEquals("v1", detail.tracks[0].externalId)
        assertEquals("Recovery", detail.tracks[1].album)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/playlists/g1", request.path)
    }

    @Test
    fun getPlaylistDetail_blankArtwork_mapsToNullCoverUrl() = runTest {
        server.enqueue(json(200, detailJson(firstArtwork = "")))

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).getPlaylistDetail("g1")

        val detail = (result as ApiResult.Success).data

        assertNull(detail.playlist.coverUrl)
        assertEquals(2, detail.tracks.size)
    }

    @Test
    fun getPlaylistDetail_notFound_propagatesHttpError() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(404)
                .setHeader("Content-Type", "application/json")
                .setBody("{}")
        )

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).getPlaylistDetail("g1")

        assertTrue(result is ApiResult.HttpError)
        assertEquals(404, (result as ApiResult.HttpError).code)
    }

    @Test
    fun createPlaylist_sendsTrimmedNameAndMapsSummary() = runTest {
        server.enqueue(
            json(
                200,
                """
                {
                  "id":"n1",
                  "name":"Nova",
                  "description":null,
                  "trackCount":0,
                  "coverUrl":null,
                  "updatedAtUtc":"2026-12-14T14:00:00Z"
                }
                """.trimIndent()
            )
        )

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).createPlaylist("  Nova  ")

        assertTrue(result is ApiResult.Success)
        val playlist = (result as ApiResult.Success).data
        assertEquals("n1", playlist.id)
        assertEquals("Nova", playlist.name)
        assertEquals(0, playlist.trackCount)
        assertTrue(playlist.isRemote)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/playlists", request.path)

        val body = request.body.readUtf8()
        assertTrue(body.contains("\"name\":\"Nova\""))
    }

    @Test
    fun createPlaylist_httpError_propagatesCodeAndApiMessage() = runTest {
        server.enqueue(json(400, """{"message":"Nome inválido."}"""))

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).createPlaylist("X")

        assertTrue(result is ApiResult.HttpError)
        val error = result as ApiResult.HttpError
        assertEquals(400, error.code)
        assertEquals("Nome inválido.", error.apiMessage)
    }

    @Test
    fun renamePlaylist_sendsOnlyNameInPatchBody() = runTest {
        server.enqueue(
            json(
                200,
                """
                {
                  "id":"g1",
                  "name":"Renomeada",
                  "description":"Mantida",
                  "trackCount":2,
                  "coverUrl":"https://img/capa.jpg",
                  "updatedAtUtc":"2026-12-15T10:00:00Z"
                }
                """.trimIndent()
            )
        )

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).renamePlaylist("g1", " Renomeada ")

        assertTrue(result is ApiResult.Success)
        val playlist = (result as ApiResult.Success).data
        assertEquals("g1", playlist.id)
        assertEquals("Renomeada", playlist.name)
        assertEquals("Mantida", playlist.description)
        assertTrue(playlist.isRemote)

        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/playlists/g1", request.path)

        // Patch parcial: apenas o nome viaja; descrição/visibilidade
        // não são sobrescritas (campos nulos omitidos na serialização).
        val body = request.body.readUtf8()
        assertEquals("""{"name":"Renomeada"}""", body)
    }

    @Test
    fun renamePlaylist_httpError_propagatesApiMessage() = runTest {
        server.enqueue(json(404, """{"message":"Playlist não encontrada."}"""))

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).renamePlaylist("g1", "Nova")

        assertTrue(result is ApiResult.HttpError)
        assertEquals("Playlist não encontrada.", (result as ApiResult.HttpError).apiMessage)
    }

    @Test
    fun deletePlaylist_successOnNoContent() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).deletePlaylist("g1")

        assertTrue(result is ApiResult.Success)

        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/playlists/g1", request.path)
    }

    @Test
    fun deletePlaylist_httpError_propagatesApiMessage() = runTest {
        server.enqueue(json(404, """{"message":"Playlist não encontrada."}"""))

        val result = RemotePlaylistRepository(
            ApiClient.createApi(server.url("/").toString())
        ).deletePlaylist("g1")

        assertTrue(result is ApiResult.HttpError)
        assertEquals(404, (result as ApiResult.HttpError).code)
        assertEquals("Playlist não encontrada.", (result as ApiResult.HttpError).apiMessage)
    }

    private fun json(code: Int, body: String): MockResponse = MockResponse()
        .setResponseCode(code)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private fun detailJson(firstArtwork: String): String = """
        {
          "id":"g1",
          "name":"Favoritas",
          "description":null,
          "updatedAtUtc":"2026-12-14T14:00:00Z",
          "tracks":[
            {"provider":"youtube","externalId":"v1","title":"Song","artist":"Eminem","album":"","durationSeconds":200,"artworkUrl":"$firstArtwork","streamUrl":"https://stream","trackNumber":null},
            {"provider":"youtube","externalId":"v2","title":"Song 2","artist":"Eminem","album":"Recovery","durationSeconds":180,"artworkUrl":"","streamUrl":"https://stream2","trackNumber":2}
          ]
        }
    """.trimIndent()
}