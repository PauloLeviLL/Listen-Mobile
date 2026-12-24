package com.paulolevill.listen.mobile.data.remote.dto

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsDtoSerializationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesSyncedLyricsWithTimestamps() {
        val payload = json.decodeFromString(
            TrackLyricsResponse.serializer(),
            """
            {
              "found":true,
              "synced":true,
              "lines":[
                {"timeSeconds":12.34,"text":"Primeira linha"},
                {"timeSeconds":70.5,"text":"Segunda linha"}
              ],
              "unexpected":"ignored"
            }
            """.trimIndent()
        )

        assertTrue(payload.found)
        assertTrue(payload.synced)
        assertEquals(2, payload.lines.size)
        assertEquals(12.34, payload.lines.first().timeSeconds!!, 0.0001)
        assertEquals("Primeira linha", payload.lines.first().text)
        assertEquals(70.5, payload.lines.last().timeSeconds!!, 0.0001)
    }

    @Test
    fun parsesPlainLyricsWithNullTimestamps() {
        val payload = json.decodeFromString(
            TrackLyricsResponse.serializer(),
            """
            {
              "found":true,
              "synced":false,
              "lines":[
                {"timeSeconds":null,"text":"Linha simples"},
                {"text":"Linha sem campo de tempo"}
              ]
            }
            """.trimIndent()
        )

        assertTrue(payload.found)
        assertFalse(payload.synced)
        assertEquals(2, payload.lines.size)
        assertNull(payload.lines.first().timeSeconds)
        assertEquals("Linha simples", payload.lines.first().text)
        assertNull(payload.lines.last().timeSeconds)
        assertEquals("Linha sem campo de tempo", payload.lines.last().text)
    }

    @Test
    fun parsesNotFoundResponseWithEmptyLines() {
        val payload = json.decodeFromString(
            TrackLyricsResponse.serializer(),
            """{"found":false,"synced":false,"lines":[]}"""
        )

        assertFalse(payload.found)
        assertFalse(payload.synced)
        assertTrue(payload.lines.isEmpty())
    }

    @Test
    fun usesDefensiveDefaultsForMissingFields() {
        val payload = json.decodeFromString(
            TrackLyricsResponse.serializer(),
            """{}"""
        )

        assertFalse(payload.found)
        assertFalse(payload.synced)
        assertTrue(payload.lines.isEmpty())
    }

    @Test
    fun encodesAndDecodesSyncedLyrics() {
        val payload = TrackLyricsResponse(
            found = true,
            synced = true,
            lines = listOf(
                LyricLineDto(timeSeconds = 12.5, text = "Linha")
            )
        )

        val encoded = json.encodeToString(TrackLyricsResponse.serializer(), payload)

        assertTrue(encoded.contains("\"found\":true"))
        assertTrue(encoded.contains("\"synced\":true"))
        assertTrue(encoded.contains("\"timeSeconds\":12.5"))
        assertTrue(encoded.contains("\"text\":\"Linha\""))

        val decoded = json.decodeFromString(TrackLyricsResponse.serializer(), encoded)
        assertEquals(payload, decoded)
    }

    @Test
    fun encodesAndDecodesPlainLyrics() {
        val payload = TrackLyricsResponse(
            found = true,
            synced = false,
            lines = listOf(
                LyricLineDto(timeSeconds = null, text = "Linha simples")
            )
        )

        val encoded = json.encodeToString(TrackLyricsResponse.serializer(), payload)
        val decoded = json.decodeFromString(TrackLyricsResponse.serializer(), encoded)

        assertEquals(payload, decoded)
        assertNull(decoded.lines.single().timeSeconds)
    }
}
