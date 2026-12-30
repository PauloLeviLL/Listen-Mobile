package com.paulolevill.listen.mobile.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogSearchStreamParserTest {

    private fun parseAll(raw: String): List<CatalogSearchStreamEvent> {
        val parser = CatalogSearchStreamParser()
        val events = mutableListOf<CatalogSearchStreamEvent>()
        raw.split('\n').forEach { line ->
            parser.feedLine(line)?.let(events::add)
        }
        parser.finish()?.let(events::add)
        return events
    }

    @Test
    fun parsesValidTracksAlbumsArtistsAndDoneEvents() {
        val raw = """
            event: tracks
            data: [{"provider":"youtube","externalId":"dQw4w9WgXcQ","title":"Song","artist":"Artist","album":"Album","durationSeconds":213,"artworkUrl":"https://img/t.jpg","streamUrl":"https://api/stream"}]

            event: albums
            data: [{"id":"al1","title":"Album","artist":"Artist","artworkUrl":"https://img/a.jpg","trackCount":10,"tracks":[],"sourceProvider":"deezer","sourceAlbumId":"100","tracksLoaded":false}]

            event: artists
            data: [{"id":"ar1","name":"Artist","subtitle":"Artista","avatarUrl":"https://img/ar.jpg"}]

            event: done
            data: {"query":"artist"}

        """.trimIndent() + "\n"

        val events = parseAll(raw)
        assertEquals(4, events.size)
        assertTrue(events[0] is CatalogSearchStreamEvent.Tracks)
        assertTrue(events[1] is CatalogSearchStreamEvent.Albums)
        assertTrue(events[2] is CatalogSearchStreamEvent.Artists)
        assertEquals(CatalogSearchStreamEvent.Done("artist"), events[3])
    }

    @Test
    fun handlesArbitraryOrderAndMultipleTracksEvents() {
        val raw = """
            event: artists
            data: [{"id":"ar1","name":"A","subtitle":"Artista","avatarUrl":""}]

            event: tracks
            data: [{"provider":"youtube","externalId":"aaa0000001A","title":"Local","artist":"A","album":"","durationSeconds":100,"artworkUrl":"","streamUrl":""}]

            event: tracks
            data: [{"provider":"youtube","externalId":"aaa0000001A","title":"Local","artist":"A","album":"","durationSeconds":100,"artworkUrl":"","streamUrl":""},{"provider":"youtube","externalId":"bbb0000002A","title":"Remote","artist":"A","album":"","durationSeconds":120,"artworkUrl":"","streamUrl":""}]

            event: done
            data: {"query":"a"}

        """.trimIndent() + "\n"

        val events = parseAll(raw)
        assertEquals(4, events.size)
        assertEquals(1, (events[1] as CatalogSearchStreamEvent.Tracks).tracks.size)
        assertEquals(2, (events[2] as CatalogSearchStreamEvent.Tracks).tracks.size)
    }

    @Test
    fun ignoresCommentsAndUnknownEventsAndSupportsCrLfAndMultilineData() {
        val raw = ": heartbeat\r\n" +
            "event: unknown\r\n" +
            "data: {\"foo\":\"bar\"}\r\n" +
            "\r\n" +
            "event: done\r\n" +
            "data: {\r\n" +
            "data: \"query\": \"radiohead\"\r\n" +
            "data: }\r\n" +
            "\r\n"

        val events = parseAll(raw)
        assertEquals(1, events.size)
        assertEquals(CatalogSearchStreamEvent.Done("radiohead"), events[0])
    }

    @Test
    fun ignoresMalformedPayloadWithoutBreakingStream() {
        val raw = """
            event: tracks
            data: {not-valid-json

            event: done
            data: {"query":"ok"}

        """.trimIndent() + "\n"

        val events = parseAll(raw)
        assertEquals(1, events.size)
        assertEquals(CatalogSearchStreamEvent.Done("ok"), events[0])
    }

    @Test
    fun handlesEofWithoutDoneAndIncompleteTrailingEvent() {
        val parser = CatalogSearchStreamParser()
        assertNull(parser.feedLine("event: tracks"))
        assertNull(parser.feedLine("data: [{\"provider\":\"youtube\",\"externalId\":\"aaa0000001A\",\"title\":\"T\",\"artist\":\"A\",\"album\":\"\",\"durationSeconds\":10,\"artworkUrl\":\"\",\"streamUrl\":\"\"}]"))
        val trailing = parser.finish()
        assertTrue(trailing is CatalogSearchStreamEvent.Tracks)
    }
}
