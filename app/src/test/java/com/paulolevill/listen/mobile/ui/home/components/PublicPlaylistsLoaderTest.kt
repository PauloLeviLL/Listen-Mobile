package com.paulolevill.listen.mobile.ui.home.components

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.PlayedPlaylistResponse
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicPlaylistsLoaderTest {

    @Test
    fun returnsEmptyWhenGuestWithoutCallingApi() = runBlocking {
        var called = false
        val state = loadPlayedCommunityPlaylists(
            currentUserId = null,
            fetchPlayedPlaylists = {
                called = true
                ApiResult.Success(emptyList())
            }
        )

        assertEquals(PublicPlaylistsUiState.Empty, state)
        assertTrue(!called)
    }

    @Test
    fun deduplicatesAndOrdersByMostRecentLastPlayedAt() = runBlocking {
        val state = loadPlayedCommunityPlaylists(
            currentUserId = "user-1",
            fetchPlayedPlaylists = {
                ApiResult.Success(
                    listOf(
                        PlayedPlaylistResponse(
                            id = "p-old",
                            name = "Old Mix",
                            creatorName = "Alice",
                            creatorUsername = "alice",
                            lastPlayedAtUtc = "2026-01-01T10:00:00Z"
                        ),
                        PlayedPlaylistResponse(
                            id = "p-new",
                            name = "New Mix",
                            creatorName = "",
                            creatorUsername = "bob",
                            lastPlayedAtUtc = "2026-03-01T10:00:00Z"
                        ),
                        PlayedPlaylistResponse(
                            id = "p-new",
                            name = "Duplicate New Mix",
                            creatorName = "Bob",
                            creatorUsername = "bob",
                            lastPlayedAtUtc = "2026-03-01T10:00:00Z"
                        )
                    )
                )
            }
        )

        assertTrue(state is PublicPlaylistsUiState.Success)
        val items = (state as PublicPlaylistsUiState.Success).items
        assertEquals(listOf("p-new", "p-old"), items.map { it.playlist.id })
        assertEquals("bob", items[0].creatorName)
        assertEquals("Alice", items[1].creatorName)
    }

    @Test
    fun returnsEmptyWhenUserHasNeverPlayedOtherUsersPlaylists() = runBlocking {
        val state = loadPlayedCommunityPlaylists(
            currentUserId = "user-1",
            fetchPlayedPlaylists = { ApiResult.Success(emptyList()) }
        )

        assertEquals(PublicPlaylistsUiState.Empty, state)
    }

    @Test
    fun returnsErrorWhenApiCallFails() = runBlocking {
        val state = loadPlayedCommunityPlaylists(
            currentUserId = "user-1",
            fetchPlayedPlaylists = { ApiResult.NetworkError("offline") }
        )

        assertTrue(state is PublicPlaylistsUiState.Error)
    }

    @Test
    fun surfacesHttpStatusCodeWhenApiMessageIsMissing() = runBlocking {
        val state = loadPlayedCommunityPlaylists(
            currentUserId = "user-1",
            fetchPlayedPlaylists = { ApiResult.HttpError(code = 404, message = null) }
        )

        assertTrue(state is PublicPlaylistsUiState.Error)
        assertTrue((state as PublicPlaylistsUiState.Error).message.contains("404"))
    }

    @Test
    fun deserializesPlayedPlaylistResponseFromApiContractJson() {
        val json = Json { ignoreUnknownKeys = true }
        val payload = """
            {
              "id": "11111111-1111-1111-1111-111111111111",
              "name": "Noite Indie",
              "description": "Seleção",
              "trackCount": 12,
              "coverUrl": "https://img.example/cover.jpg",
              "customCoverUrl": null,
              "creatorName": "Ana",
              "creatorUsername": "ana_m",
              "lastPlayedAtUtc": "2026-12-30T19:00:00Z"
            }
        """.trimIndent()

        val dto = json.decodeFromString(PlayedPlaylistResponse.serializer(), payload)
        assertEquals("11111111-1111-1111-1111-111111111111", dto.id)
        assertEquals("Noite Indie", dto.name)
        assertEquals(12, dto.trackCount)
        assertEquals("Ana", dto.resolvedCreatorName())
        assertEquals("https://img.example/cover.jpg", dto.toPlaylist().coverUrl)
    }
}
