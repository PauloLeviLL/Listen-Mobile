package com.paulolevill.listen.mobile.data.playlist

import com.paulolevill.listen.mobile.data.remote.dto.PlaylistDetailResponse
import com.paulolevill.listen.mobile.data.remote.dto.PlaylistSummaryResponse
import com.paulolevill.listen.mobile.data.remote.dto.TrackKeyDto
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * Converte DTOs remotos de playlist no modelo local [Playlist].
 *
 * Decisões de mapeamento (contratos da API, Etapa 7):
 * - A API não expõe CreatedAtUtc nem IsPublic nas respostas; [Playlist.createdAt]
 *   usa [PlaylistSummaryResponse.updatedAtUtc] como proxy e [Playlist.isPublic]
 *   assume o default privado da API (false).
 * - [Playlist.coverId] (presets locais) não tem equivalente remoto; playlists
 *   remotas recebem null e usam [Playlist.coverUrl].
 */
object PlaylistMapper {

    fun parseTimestampToEpochMillis(value: String): Long? = try {
        Instant.parse(value).toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }

    fun toPlaylist(summary: PlaylistSummaryResponse): Playlist {
        val updatedAt = parseTimestampToEpochMillis(summary.updatedAtUtc)
        val customCoverUrl = summary.customCoverUrl?.trim()?.takeIf { it.isNotEmpty() }
        val effectiveCoverUrl = customCoverUrl
            ?: summary.coverUrl?.trim()?.takeIf { it.isNotEmpty() }

        return Playlist(
            id = summary.id,
            name = summary.name,
            createdAt = updatedAt ?: 0L,
            coverId = null,
            isPublic = false,
            description = summary.description,
            trackCount = summary.trackCount,
            coverUrl = effectiveCoverUrl,
            customCoverUrl = customCoverUrl,
            updatedAtUtc = updatedAt,
            isRemote = true
        )
    }

    fun toPlaylist(detail: PlaylistDetailResponse): Playlist {
        val updatedAt = parseTimestampToEpochMillis(detail.updatedAtUtc)
        val customCoverUrl = detail.customCoverUrl?.trim()?.takeIf { it.isNotEmpty() }
        val fallbackCoverUrl = detail.coverUrl?.trim()?.takeIf { it.isNotEmpty() }
            ?: detail.tracks
                .firstOrNull()
                ?.artworkUrl
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

        return Playlist(
            id = detail.id,
            name = detail.name,
            createdAt = updatedAt ?: 0L,
            coverId = null,
            isPublic = false,
            description = detail.description,
            trackCount = detail.tracks.size,
            coverUrl = customCoverUrl ?: fallbackCoverUrl,
            customCoverUrl = customCoverUrl,
            updatedAtUtc = updatedAt,
            isRemote = true
        )
    }

    fun toTrackKeys(tracks: List<YouTubeCatalogTrack>): List<TrackKeyDto> =
        tracks.map { track ->
            TrackKeyDto(
                provider = track.provider,
                externalId = track.externalId
            )
        }
}