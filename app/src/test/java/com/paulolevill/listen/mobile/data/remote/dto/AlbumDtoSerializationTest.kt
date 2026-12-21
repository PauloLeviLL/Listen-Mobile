package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumDtoSerializationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesLoadedTracklist() {
        val payload = json.decodeFromString(
            AlbumTracklistResponse.serializer(),
            """
            {
              "status":"loaded",
              "expectedTracks":2,
              "tracks":[
                {"provider":"youtube","externalId":"t1","title":"Song A","artist":"Eminem","album":"Recovery","durationSeconds":200,"artworkUrl":"https://img","streamUrl":"https://s1","trackNumber":1},
                {"provider":"youtube","externalId":"t2","title":"Song B","artist":"Eminem","album":"Recovery","durationSeconds":180,"artworkUrl":"https://img","streamUrl":"https://s2","trackNumber":2}
              ]
            }
            """.trimIndent()
        )

        assertEquals("loaded", payload.status)
        assertEquals(2, payload.expectedTracks)
        assertEquals(2, payload.tracks.size)
        assertEquals("t1", payload.tracks.first().externalId)
        assertEquals(1, payload.tracks.first().trackNumber)
    }

    @Test
    fun parsesTracklistWithNullTrackNumber() {
        val payload = json.decodeFromString(
            AlbumTracklistResponse.serializer(),
            """{"status":"partial","expectedTracks":1,"tracks":[{"provider":"deezer","externalId":"d1","title":"Song","artist":"Eminem","album":"Recovery","durationSeconds":120,"artworkUrl":"","streamUrl":"","trackNumber":null}]}"""
        )

        assertEquals("partial", payload.status)
        assertNull(payload.tracks.single().trackNumber)
        assertEquals("", payload.tracks.single().streamUrl)
    }

    @Test
    fun parsesEmptyTracklist() {
        val payload = json.decodeFromString(
            AlbumTracklistResponse.serializer(),
            """{"status":"empty","expectedTracks":0,"tracks":[]}"""
        )

        assertEquals("empty", payload.status)
        assertEquals(0, payload.expectedTracks)
        assertTrue(payload.tracks.isEmpty())
    }

    @Test
    fun parsesTracklistWithUnknownKeys() {
        val payload = json.decodeFromString(
            AlbumTracklistResponse.serializer(),
            """{"status":"loaded","expectedTracks":1,"tracks":[{"provider":"youtube","externalId":"t1","title":"Song","artist":"Eminem","album":"","durationSeconds":1,"artworkUrl":"","streamUrl":"https://s","trackNumber":1,"extra":"x"}],"unexpected":true}"""
        )

        assertEquals("loaded", payload.status)
        assertEquals(1, payload.tracks.size)
    }

    @Test
    fun usesDefensiveDefaultsForMissingFields() {
        val payload = json.decodeFromString(
            AlbumTracklistResponse.serializer(),
            """{}"""
        )

        assertEquals("", payload.status)
        assertEquals(0, payload.expectedTracks)
        assertTrue(payload.tracks.isEmpty())
    }

    @Test
    fun encodesTracklist() {
        val payload = AlbumTracklistResponse(
            status = "loaded",
            expectedTracks = 1,
            tracks = listOf(
                YouTubeCatalogTrack(
                    provider = "youtube",
                    externalId = "t1",
                    title = "Song",
                    artist = "Eminem",
                    album = "Recovery",
                    durationSeconds = 200,
                    artworkUrl = "",
                    streamUrl = "https://s",
                    trackNumber = 1
                )
            )
        )

        val encoded = json.encodeToString(AlbumTracklistResponse.serializer(), payload)

        assertTrue(encoded.contains("\"status\":\"loaded\""))
        assertTrue(encoded.contains("\"expectedTracks\":1"))
        assertTrue(encoded.contains("\"externalId\":\"t1\""))
    }
}
