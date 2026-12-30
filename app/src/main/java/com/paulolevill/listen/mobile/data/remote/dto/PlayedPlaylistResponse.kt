package com.paulolevill.listen.mobile.data.remote.dto

import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.playlist.PlaylistMapper
import kotlinx.serialization.Serializable

@Serializable
data class PlayedPlaylistResponse(
    val id: String,
    val name: String,
    val description: String? = null,
    val trackCount: Int = 0,
    val coverUrl: String? = null,
    val customCoverUrl: String? = null,
    val creatorName: String = "",
    val creatorUsername: String = "",
    val lastPlayedAtUtc: String = ""
) {
    fun toPlaylist(): Playlist {
        val lastPlayed = PlaylistMapper.parseTimestampToEpochMillis(lastPlayedAtUtc)
        val cleanCustomCover = customCoverUrl?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCover = cleanCustomCover ?: coverUrl?.trim()?.takeIf { it.isNotEmpty() }
        return Playlist(
            id = id,
            name = name,
            createdAt = lastPlayed ?: 0L,
            coverId = null,
            isPublic = true,
            description = description,
            trackCount = trackCount,
            coverUrl = cleanCover,
            customCoverUrl = cleanCustomCover,
            updatedAtUtc = lastPlayed,
            isRemote = true
        )
    }

    fun resolvedCreatorName(): String =
        creatorName.trim().ifBlank { creatorUsername.trim() }
}
