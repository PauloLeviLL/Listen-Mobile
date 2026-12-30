package com.paulolevill.listen.mobile.ui.home.components

import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.dto.PlayedPlaylistResponse
import kotlinx.coroutines.runBlocking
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
}
