package com.paulolevill.listen.mobile.data.remote

import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.CatalogSearchOverviewResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

sealed interface CatalogSearchStreamEvent {
    data class Tracks(val tracks: List<YouTubeCatalogTrack>) : CatalogSearchStreamEvent
    data class Albums(val albums: List<RecommendedAlbumResponse>) : CatalogSearchStreamEvent
    data class Artists(val artists: List<ArtistCardDto>) : CatalogSearchStreamEvent
    data class Done(val query: String) : CatalogSearchStreamEvent
}

@Serializable
private data class StreamDonePayload(
    @SerialName("query") val query: String = ""
)

class CatalogSearchStreamParser(
    private val json: Json = ApiClient.json
) {
    private var currentEvent: String? = null
    private val dataLines = mutableListOf<String>()

    fun feedLine(rawLine: String): CatalogSearchStreamEvent? {
        val line = rawLine.removeSuffix("\r")

        if (line.isEmpty()) {
            return flushEvent()
        }

        if (line.startsWith(":")) {
            return null
        }

        val colonIndex = line.indexOf(':')
        val field: String
        val value: String
        if (colonIndex == -1) {
            field = line
            value = ""
        } else {
            field = line.substring(0, colonIndex)
            val afterColon = line.substring(colonIndex + 1)
            value = if (afterColon.startsWith(" ")) afterColon.substring(1) else afterColon
        }

        when (field) {
            "event" -> currentEvent = value
            "data" -> dataLines.add(value)
            else -> Unit // Ignore unknown SSE fields (e.g. id, retry)
        }
        return null
    }

    fun finish(): CatalogSearchStreamEvent? = flushEvent()

    private fun flushEvent(): CatalogSearchStreamEvent? {
        val eventName = currentEvent
        val hasData = dataLines.isNotEmpty()
        val payload = if (hasData) dataLines.joinToString("\n") else ""

        currentEvent = null
        dataLines.clear()

        if (eventName.isNullOrBlank() || !hasData) {
            return null
        }

        return try {
            when (eventName) {
                "tracks" -> CatalogSearchStreamEvent.Tracks(
                    json.decodeFromString(ListSerializer(YouTubeCatalogTrack.serializer()), payload)
                )
                "albums" -> CatalogSearchStreamEvent.Albums(
                    json.decodeFromString(ListSerializer(RecommendedAlbumResponse.serializer()), payload)
                )
                "artists" -> CatalogSearchStreamEvent.Artists(
                    json.decodeFromString(ListSerializer(ArtistCardDto.serializer()), payload)
                )
                "done" -> {
                    val done = json.decodeFromString(StreamDonePayload.serializer(), payload)
                    CatalogSearchStreamEvent.Done(done.query)
                }
                else -> null
            }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

internal fun deduplicateCatalogTracks(tracks: List<YouTubeCatalogTrack>): List<YouTubeCatalogTrack> {
    if (tracks.size <= 1) return tracks
    val seen = HashSet<String>(tracks.size)
    return tracks.filter { track ->
        val key = "${track.provider.trim().lowercase()}:${track.externalId.trim()}"
        seen.add(key)
    }
}

internal fun reduceCatalogSearchStreamEvent(
    current: CatalogSearchOverviewResponse,
    event: CatalogSearchStreamEvent
): CatalogSearchOverviewResponse = when (event) {
    is CatalogSearchStreamEvent.Tracks -> current.copy(
        tracks = deduplicateCatalogTracks(event.tracks)
    )
    is CatalogSearchStreamEvent.Albums -> current.copy(
        albums = event.albums
    )
    is CatalogSearchStreamEvent.Artists -> current.copy(
        artists = event.artists
    )
    is CatalogSearchStreamEvent.Done -> current
}
