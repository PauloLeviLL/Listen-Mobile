package com.paulolevill.listen.mobile.data.remote.dto

import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.playlist.PlaylistMapper
import kotlinx.serialization.Serializable

@Serializable
data class PublicUserResponse(
    val username: String,
    val displayName: String = "",
    val avatarUrl: String? = null,
    val followersCount: Int = 0,
    val followingCount: Int = 0
)

@Serializable
data class UserSearchResponse(
    val users: List<PublicUserResponse> = emptyList(),
    val offset: Int = 0,
    val limit: Int = 20
)

@Serializable
data class UserListResponse(
    val users: List<PublicUserResponse> = emptyList(),
    val offset: Int = 0,
    val limit: Int = 20,
    val totalCount: Int = 0
)

@Serializable
data class UserFollowStatusResponse(
    val isFollowing: Boolean = false
)

@Serializable
data class PublicProfileTrackResponse(
    val provider: String,
    val externalId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSeconds: Int = 0,
    val artworkUrl: String? = null
) {
    fun toYouTubeCatalogTrack(): YouTubeCatalogTrack = YouTubeCatalogTrack(
        provider = provider,
        externalId = externalId,
        title = title,
        artist = artist,
        album = album,
        durationSeconds = durationSeconds,
        artworkUrl = artworkUrl.orEmpty()
    )
}

@Serializable
data class PublicProfileTrackPageResponse(
    val items: List<PublicProfileTrackResponse> = emptyList(),
    val offset: Int = 0,
    val limit: Int = 20,
    val totalCount: Int = 0
)

@Serializable
data class PublicProfilePlaylistResponse(
    val id: String,
    val name: String,
    val description: String? = null,
    val trackCount: Int = 0,
    val coverUrl: String? = null,
    val updatedAtUtc: String = "",
    val customCoverUrl: String? = null
) {
    fun toPlaylist(): Playlist {
        val updatedAt = PlaylistMapper.parseTimestampToEpochMillis(updatedAtUtc)
        val cleanCustomCover = customCoverUrl?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCover = cleanCustomCover ?: coverUrl?.trim()?.takeIf { it.isNotEmpty() }
        return Playlist(
            id = id,
            name = name,
            createdAt = updatedAt ?: 0L,
            coverId = null,
            isPublic = true,
            description = description,
            trackCount = trackCount,
            coverUrl = cleanCover,
            customCoverUrl = cleanCustomCover,
            updatedAtUtc = updatedAt,
            isRemote = true
        )
    }
}

@Serializable
data class PublicProfilePlaylistPageResponse(
    val items: List<PublicProfilePlaylistResponse> = emptyList(),
    val offset: Int = 0,
    val limit: Int = 20,
    val totalCount: Int = 0
)
