package com.paulolevill.listen.mobile.data.social

import com.paulolevill.listen.mobile.data.playlist.PlaylistMapper
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistDetailResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicProfilePlaylistPageResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicProfileTrackPageResponse
import com.paulolevill.listen.mobile.data.remote.dto.PublicUserResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserListResponse
import com.paulolevill.listen.mobile.data.remote.dto.UserSearchResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialHelpersAndDtosTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `filterOutCurrentUser remove proprio usuario ignorando maiusculas e espacos`() {
        val users = listOf(
            PublicUserResponse(username = "PauloLevi", displayName = "Paulo Levi"),
            PublicUserResponse(username = "ana_silva", displayName = "Ana Silva"),
            PublicUserResponse(username = "joao", displayName = "João")
        )
        val filtered = filterOutCurrentUser(users, "  paulolevi  ")
        assertEquals(listOf("ana_silva", "joao"), filtered.map { it.username })
    }

    @Test
    fun `isSameUser compara username normalizado`() {
        assertTrue(isSameUser("PauloLevi", "paulolevi"))
        assertFalse(isSameUser("ana", "paulolevi"))
        assertFalse(isSameUser("ana", null))
    }

    @Test
    fun `applyFollowToggleCounts incrementa decrementa e nunca fica negativo`() {
        assertEquals(11, applyFollowToggleCounts(10, nowFollowing = true))
        assertEquals(9, applyFollowToggleCounts(10, nowFollowing = false))
        assertEquals(0, applyFollowToggleCounts(0, nowFollowing = false))
    }

    @Test
    fun `desserializa perfil publico playlists publicas curtidas e listas paginadas`() {
        val search = json.decodeFromString(
            UserSearchResponse.serializer(),
            """{"users":[{"username":"ana","displayName":"Ana","avatarUrl":"https://cdn.test/a.jpg","followersCount":5,"followingCount":3}],"offset":0,"limit":20}"""
        )
        assertEquals(1, search.users.size)
        assertEquals("ana", search.users[0].username)
        assertEquals(5, search.users[0].followersCount)

        val followers = json.decodeFromString(
            UserListResponse.serializer(),
            """{"users":[{"username":"bob","displayName":"Bob"}],"offset":0,"limit":20,"totalCount":42}"""
        )
        assertEquals(42, followers.totalCount)
        assertEquals("bob", followers.users[0].username)

        val likes = json.decodeFromString(
            PublicProfileTrackPageResponse.serializer(),
            """{"items":[{"provider":"youtube","externalId":"v1","title":"Song","artist":"Artist","artworkUrl":"https://img.test/1.jpg"}],"offset":0,"limit":20,"totalCount":1}"""
        )
        val catalogTrack = likes.items[0].toYouTubeCatalogTrack()
        assertEquals("youtube", catalogTrack.provider)
        assertEquals("v1", catalogTrack.externalId)
        assertEquals("https://img.test/1.jpg", catalogTrack.artworkUrl)

        val playlists = json.decodeFromString(
            PublicProfilePlaylistPageResponse.serializer(),
            """{"items":[{"id":"pl-1","name":"Mix","trackCount":3,"coverUrl":"https://img.test/p.jpg","updatedAtUtc":"2026-12-29T10:00:00Z"}],"offset":0,"limit":20,"totalCount":1}"""
        )
        val playlist = playlists.items[0].toPlaylist()
        assertEquals("pl-1", playlist.id)
        assertEquals("https://img.test/p.jpg", playlist.coverUrl)
        assertTrue(playlist.isRemote)
        assertTrue(playlist.isPublic)
    }

    @Test
    fun `public profile playlist prioriza customCoverUrl e ignora visibilidade`() {
        val playlists = json.decodeFromString(
            PublicProfilePlaylistPageResponse.serializer(),
            """{"items":[{"id":"pl-2","name":"Custom","trackCount":2,"coverUrl":"https://img.test/auto.jpg","customCoverUrl":"https://b2.test/custom.png","updatedAtUtc":"2026-12-29T10:00:00Z"}],"offset":0,"limit":20,"totalCount":1}"""
        )
        val pl = playlists.items[0].toPlaylist()
        assertEquals("https://b2.test/custom.png", pl.customCoverUrl)
        assertEquals("https://b2.test/custom.png", pl.coverUrl)

        val summary = json.decodeFromString(
            PlaylistSummaryResponse.serializer(),
            """{"id":"s-1","name":"Any","trackCount":1,"updatedAtUtc":"2026-12-29T10:00:00Z"}"""
        )
        assertTrue(PlaylistMapper.toPlaylist(summary).isPublic)

        val detail = json.decodeFromString(
            PlaylistDetailResponse.serializer(),
            """{"id":"d-1","name":"Any","updatedAtUtc":"2026-12-29T10:00:00Z"}"""
        )
        assertTrue(PlaylistMapper.toPlaylist(detail).isPublic)
    }
}
