package com.paulolevill.listen.mobile.ui.home

import com.paulolevill.listen.mobile.ui.home.components.RecommendedTrackUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTrackFilterTest {

    private val sampleTracks = listOf(
        RecommendedTrackUi(id = "1", title = "Tempo Perdido", artist = "Legião Urbana"),
        RecommendedTrackUi(id = "2", title = "Aquarela do Brasil", artist = "Ary Barroso"),
        RecommendedTrackUi(id = "3", title = "Midnight City", artist = "M83")
    )

    @Test
    fun `consulta vazia ou apenas espacos retorna lista completa`() {
        assertEquals(sampleTracks, filterHomeTracks(sampleTracks, ""))
        assertEquals(sampleTracks, filterHomeTracks(sampleTracks, "   "))
    }

    @Test
    fun `filtra por titulo ignorando maiusculas e minusculas`() {
        val result = filterHomeTracks(sampleTracks, "tempo")
        assertEquals(listOf("1"), result.map { it.id })
    }

    @Test
    fun `filtra por artista ignorando maiusculas e minusculas`() {
        val result = filterHomeTracks(sampleTracks, "m83")
        assertEquals(listOf("3"), result.map { it.id })
    }

    @Test
    fun `remove espacos nas extremidades da consulta`() {
        val result = filterHomeTracks(sampleTracks, "  ary barroso  ")
        assertEquals(listOf("2"), result.map { it.id })
    }

    @Test
    fun `retorna lista vazia quando nao ha correspondencia`() {
        val result = filterHomeTracks(sampleTracks, "inexistente")
        assertTrue(result.isEmpty())
    }
}
