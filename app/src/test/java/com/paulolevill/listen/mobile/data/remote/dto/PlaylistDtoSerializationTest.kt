package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistDtoSerializationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesSummaryResponseWithUnknownKeys() {
        val payload = json.decodeFromString(
            PlaylistSummaryResponse.serializer(),
            """
            {
              "id":"11111111-2222-3333-4444-555555555555",
              "name":"Favoritas",
              "description":"Minhas favoritas",
              "trackCount":3,
              "coverUrl":"https://img/capa.jpg",
              "updatedAtUtc":"2026-12-14T14:00:00Z",
              "unexpected":"value"
            }
            """.trimIndent()
        )

        assertEquals("11111111-2222-3333-4444-555555555555", payload.id)
        assertEquals("Favoritas", payload.name)
        assertEquals("Minhas favoritas", payload.description)
        assertEquals(3, payload.trackCount)
        assertEquals("https://img/capa.jpg", payload.coverUrl)
        assertEquals("2026-12-14T14:00:00Z", payload.updatedAtUtc)
    }

    @Test
    fun parsesSummaryWithNullOptionals() {
        val payload = json.decodeFromString(
            PlaylistSummaryResponse.serializer(),
            """{"id":"a1","name":"Vazia","description":null,"trackCount":0,"coverUrl":null,"updatedAtUtc":""}"""
        )

        assertNull(payload.description)
        assertNull(payload.coverUrl)
        assertEquals(0, payload.trackCount)
        assertEquals("", payload.updatedAtUtc)
    }

    @Test
    fun parsesDetailResponseWithTracks() {
        val payload = json.decodeFromString(
            PlaylistDetailResponse.serializer(),
            """
            {
              "id":"a1",
              "name":"Favoritas",
              "description":null,
              "updatedAtUtc":"2026-12-14T14:00:00Z",
              "tracks":[
                {"provider":"youtube","externalId":"v1","title":"Song","artist":"Eminem","album":"","durationSeconds":200,"artworkUrl":"https://img","streamUrl":"https://stream","trackNumber":null},
                {"provider":"youtube","externalId":"v2","title":"Song 2","artist":"Eminem","album":"Recovery","durationSeconds":180,"artworkUrl":"","streamUrl":"https://stream2","trackNumber":2}
              ],
              "unexpected":true
            }
            """.trimIndent()
        )

        assertEquals("a1", payload.id)
        assertEquals(2, payload.tracks.size)
        assertEquals("v1", payload.tracks[0].externalId)
        assertNull(payload.tracks[0].trackNumber)
        assertEquals("Recovery", payload.tracks[1].album)
    }

    @Test
    fun parsesPublicPageResponse() {
        val payload = json.decodeFromString(
            PublicPlaylistPageResponse.serializer(),
            """
            {
              "items":[
                {"id":"a1","name":"Publica","description":"aberta","trackCount":1,"coverUrl":null,"updatedAtUtc":"2026-12-14T14:00:00Z"}
              ],
              "offset":0,
              "limit":20,
              "totalCount":1
            }
            """.trimIndent()
        )

        assertEquals(1, payload.items.size)
        assertEquals("Publica", payload.items.single().name)
        assertEquals(1, payload.totalCount)
        assertEquals(20, payload.limit)
    }

    @Test
    fun parsesTrackAddResponse() {
        val payload = json.decodeFromString(
            PlaylistTrackAddResponse.serializer(),
            """{"playlistId":"a1","externalId":"v1"}"""
        )

        assertEquals("a1", payload.playlistId)
        assertEquals("v1", payload.externalId)
    }

    @Test
    fun encodesCreateRequestWithExplicitValues() {
        val encoded = json.encodeToString(
            CreatePlaylistRequest.serializer(),
            CreatePlaylistRequest(
                name = "Nova",
                description = "desc",
                isPublic = true
            )
        )

        assertTrue(encoded.contains("\"name\":\"Nova\""))
        assertTrue(encoded.contains("\"description\":\"desc\""))
        assertTrue(encoded.contains("\"isPublic\":true"))
    }

    @Test
    fun encodesUpdateRequestOmittingNulls() {
        val encoded = json.encodeToString(
            UpdatePlaylistRequest.serializer(),
            UpdatePlaylistRequest(name = "Nova")
        )

        assertEquals("""{"name":"Nova"}""", encoded)
    }

    @Test
    fun encodesUpdateRequestWithExplicitFalseVisibility() {
        val encoded = json.encodeToString(
            UpdatePlaylistRequest.serializer(),
            UpdatePlaylistRequest(name = "Nova", isPublic = false)
        )

        assertTrue(encoded.contains("\"isPublic\":false"))
    }

    @Test
    fun encodesReorderRequestPreservingOrder() {
        val encoded = json.encodeToString(
            ReorderPlaylistTracksRequest.serializer(),
            ReorderPlaylistTracksRequest(
                tracks = listOf(
                    TrackKeyDto(provider = "youtube", externalId = "v2"),
                    TrackKeyDto(provider = "youtube", externalId = "v1")
                )
            )
        )

        assertTrue(encoded.indexOf("v2") < encoded.indexOf("v1"))
        assertFalse(encoded.contains("v3"))
    }
}