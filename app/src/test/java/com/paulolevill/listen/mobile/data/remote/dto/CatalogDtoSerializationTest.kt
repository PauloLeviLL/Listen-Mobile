package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogDtoSerializationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesOverviewResponseWithUnknownKeys() {
        val payload = json.decodeFromString(
            CatalogSearchOverviewResponse.serializer(),
            """
            {
              "query":"Eminem",
              "artists":[{"id":"a1","name":"Eminem","subtitle":"Artista","avatarUrl":"https://img","extra":"ignored"}],
              "albums":[{"id":"alb1","title":"Recovery","artist":"Eminem","artworkUrl":"https://img","trackCount":17,"tracks":[],"sourceProvider":"deezer","sourceAlbumId":"123","tracksLoaded":false,"extra":1}],
              "tracks":[{"provider":"youtube","externalId":"v1","title":"Song","artist":"Eminem","album":"","durationSeconds":200,"artworkUrl":"https://img","streamUrl":"https://stream","trackNumber":1,"foo":"bar"}],
              "unexpected":"value"
            }
            """.trimIndent()
        )

        assertEquals("Eminem", payload.query)
        assertEquals("a1", payload.artists.single().id)
        assertEquals("123", payload.albums.single().sourceAlbumId)
        assertEquals("v1", payload.tracks.single().externalId)
    }

    @Test
    fun parsesAlbumWithNullOptionalsAndDefaults() {
        val album = json.decodeFromString(
            RecommendedAlbumResponse.serializer(),
            """{"id":"alb1","title":"Infinite EP","artist":"Eminem","artworkUrl":"","trackCount":0,"tracks":[],"sourceProvider":null,"sourceAlbumId":null,"tracksLoaded":false}"""
        )

        assertNull(album.sourceProvider)
        assertNull(album.sourceAlbumId)
        assertFalse(album.tracksLoaded)
        assertTrue(album.tracks.isEmpty())
    }

    @Test
    fun parsesTrackWithNullTrackNumber() {
        val track = json.decodeFromString(
            YouTubeCatalogTrack.serializer(),
            """{"provider":"youtube","externalId":"v1","title":"Song","artist":"Eminem","album":"","durationSeconds":120,"artworkUrl":"","streamUrl":"https://s","trackNumber":null}"""
        )

        assertNull(track.trackNumber)
        assertEquals("", track.album)
        assertEquals(120, track.durationSeconds)
    }
}
