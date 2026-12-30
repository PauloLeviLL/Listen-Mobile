package com.paulolevill.listen.mobile.ui.components

import com.paulolevill.listen.mobile.data.remote.dto.ArtistCardDto
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class LazyStableKeysTest {

    @Test
    fun uniqueItemsKeepSameSemanticKeyAfterReorder() {
        val a = YouTubeCatalogTrack(provider = "youtube", externalId = "aaa", title = "A", artist = "Art")
        val b = YouTubeCatalogTrack(provider = "deezer", externalId = "bbb", title = "B", artist = "Art")

        val keysOriginal = listOf(a, b).stableUniqueKeys(::stableTrackKey)
        val keysReordered = listOf(b, a).stableUniqueKeys(::stableTrackKey)

        assertEquals(listOf("track:youtube:aaa", "track:deezer:bbb"), keysOriginal)
        assertEquals(listOf("track:deezer:bbb", "track:youtube:aaa"), keysReordered)
    }

    @Test
    fun duplicateItemsReceiveDeterministicSuffixWithoutDroppingData() {
        val a1 = ArtistCardDto(id = "art-1", name = "One")
        val a2 = ArtistCardDto(id = "art-1", name = "One")
        val b = ArtistCardDto(id = "art-2", name = "Two")

        val keys = listOf(a1, b, a2).stableUniqueKeys(::stableArtistKey)
        assertEquals(listOf("artist:art-1", "artist:art-2", "artist:art-1#2"), keys)
    }

    @Test
    fun albumKeyUsesProviderAndSourceAlbumIdWhenAvailable() {
        val withSource = RecommendedAlbumResponse(
            id = "local-1",
            title = "Album",
            artist = "Artist",
            sourceProvider = "Deezer",
            sourceAlbumId = "42"
        )
        val withoutSource = RecommendedAlbumResponse(
            id = "fallback-9",
            title = "Album",
            artist = "Artist"
        )

        assertEquals("album:deezer:42", stableAlbumKey(withSource))
        assertEquals("album:id:fallback-9", stableAlbumKey(withoutSource))
    }
}
