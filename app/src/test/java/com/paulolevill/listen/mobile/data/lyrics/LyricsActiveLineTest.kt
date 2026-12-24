package com.paulolevill.listen.mobile.data.lyrics

import com.paulolevill.listen.mobile.data.remote.dto.LyricLineDto
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsActiveLineTest {

    @Test
    fun returnsMinusOneForEmptyList() {
        assertEquals(-1, findActiveLyricIndex(emptyList(), 10_000L))
    }

    @Test
    fun returnsMinusOneForPlainLyricsWithoutTimestamps() {
        val lines = listOf(
            LyricLineDto(timeSeconds = null, text = "Linha um"),
            LyricLineDto(timeSeconds = null, text = "Linha dois")
        )

        assertEquals(-1, findActiveLyricIndex(lines, 10_000L))
    }

    @Test
    fun returnsFirstLineBeforeFirstTimestamp() {
        val lines = listOf(
            LyricLineDto(timeSeconds = 10.0, text = "Primeira"),
            LyricLineDto(timeSeconds = 20.0, text = "Segunda")
        )

        assertEquals(0, findActiveLyricIndex(lines, 9_999L))
    }

    @Test
    fun returnsLineAtExactTimestamp() {
        val lines = listOf(
            LyricLineDto(timeSeconds = 10.0, text = "Primeira"),
            LyricLineDto(timeSeconds = 20.5, text = "Segunda"),
            LyricLineDto(timeSeconds = 30.0, text = "Terceira")
        )

        assertEquals(0, findActiveLyricIndex(lines, 10_000L))
        assertEquals(1, findActiveLyricIndex(lines, 20_500L))
        assertEquals(2, findActiveLyricIndex(lines, 30_000L))
    }

    @Test
    fun returnsCurrentLineBetweenTimestamps() {
        val lines = listOf(
            LyricLineDto(timeSeconds = 10.0, text = "Primeira"),
            LyricLineDto(timeSeconds = 20.5, text = "Segunda"),
            LyricLineDto(timeSeconds = 30.0, text = "Terceira")
        )

        assertEquals(0, findActiveLyricIndex(lines, 10_001L))
        assertEquals(0, findActiveLyricIndex(lines, 20_499L))
        assertEquals(1, findActiveLyricIndex(lines, 20_501L))
        assertEquals(1, findActiveLyricIndex(lines, 29_999L))
    }

    @Test
    fun returnsLastLineAfterLastTimestamp() {
        val lines = listOf(
            LyricLineDto(timeSeconds = 10.0, text = "Primeira"),
            LyricLineDto(timeSeconds = 20.5, text = "Segunda")
        )

        assertEquals(1, findActiveLyricIndex(lines, 120_000L))
    }

    @Test
    fun ignoresNullTimestampsWhenOtherLinesAreSynced() {
        val lines = listOf(
            LyricLineDto(timeSeconds = null, text = "Sem tempo"),
            LyricLineDto(timeSeconds = 10.0, text = "Primeira"),
            LyricLineDto(timeSeconds = null, text = "Outra sem tempo"),
            LyricLineDto(timeSeconds = 20.0, text = "Segunda")
        )

        assertEquals(1, findActiveLyricIndex(lines, 10_000L))
        assertEquals(3, findActiveLyricIndex(lines, 20_500L))
    }

    @Test
    fun ignoresInvalidTimestamps() {
        val lines = listOf(
            LyricLineDto(timeSeconds = Double.NaN, text = "NaN"),
            LyricLineDto(timeSeconds = -1.0, text = "Negativo"),
            LyricLineDto(timeSeconds = Double.POSITIVE_INFINITY, text = "Infinito")
        )

        assertEquals(-1, findActiveLyricIndex(lines, 10_000L))
    }
}
