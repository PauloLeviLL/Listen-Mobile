package com.paulolevill.listen.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumArtworkThemeTest {

    private fun packArgb(r: Int, g: Int, b: Int, a: Int = 255): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    @Test
    fun `fallback padrao quando nao ha amostras validas ou base nula`() {
        assertEquals(DEFAULT_ALBUM_ARTWORK_THEME, createAlbumArtworkTheme(null))
        assertNull(selectVibrantColor(emptyList()))
        assertEquals(
            DEFAULT_ALBUM_ARTWORK_THEME,
            resolveAlbumArtworkThemeFromPixels(IntArray(48 * 48) { packArgb(255, 255, 255, 255) })
        )
    }

    @Test
    fun `extrai amostras ignorando pixels transparentes e calcula populacao total`() {
        val pixels = IntArray(100) { index ->
            if (index < 60) packArgb(200, 30, 40, a = 255)
            else packArgb(0, 255, 0, a = 100)
        }
        val samples = extractArtworkColorSamples(pixels)
        assertEquals(1, samples.size)
        assertEquals(60, samples.first().population)
        assertEquals(60, samples.first().totalPopulation)
    }

    @Test
    fun `seleciona cor vibrante em vez de cor neutra dominante`() {
        val samples = listOf(
            ArtworkColorSample(red = 30, green = 30, blue = 32, population = 1800, totalPopulation = 2304),
            ArtworkColorSample(red = 190, green = 42, blue = 48, population = 504, totalPopulation = 2304)
        )
        val selected = selectVibrantColor(samples)
        assertNotNull(selected)
        val theme = createAlbumArtworkTheme(selected)
        assertEquals("#ffffff", theme.lyricsText)
        assertTrue(theme.base.matches(Regex("^#[0-9a-f]{6}$")))
        assertTrue(theme.middle.matches(Regex("^#[0-9a-f]{6}$")))
        assertTrue(theme.lyricsAccent.matches(Regex("^#[0-9a-f]{6}$")))
    }

    @Test
    fun `rejeita cores muito claras com luminancia relativa acima de 0_17`() {
        val samples = listOf(
            ArtworkColorSample(red = 240, green = 220, blue = 200, population = 1000, totalPopulation = 1000)
        )
        assertNull(selectVibrantColor(samples))
    }

    @Test
    fun `gradiente possui exatamente 0_0 base, 0_5 middle e 1_0 preto absoluto`() {
        val theme = createAlbumArtworkTheme("#8c1d24")
        val stops = getLyricsGradientStops(theme)
        assertEquals(3, stops.size)
        assertEquals(0.0f, stops[0].first, 0.0001f)
        assertEquals(theme.baseColor, stops[0].second)
        assertEquals(0.5f, stops[1].first, 0.0001f)
        assertEquals(theme.middleColor, stops[1].second)
        assertEquals(1.0f, stops[2].first, 0.0001f)
        assertEquals(Color.Black, stops[2].second)
    }

    @Test
    fun `request guard invalida resultados antigos quando nova extracao inicia ou cancela`() {
        val guard = AlbumArtworkThemeRequestGuard()
        val first = guard.start()
        assertTrue(guard.isCurrent(first))

        val second = guard.start()
        assertFalse(guard.isCurrent(first))
        assertTrue(guard.isCurrent(second))

        guard.cancel(first)
        assertTrue(guard.isCurrent(second))

        guard.cancel(second)
        assertFalse(guard.isCurrent(second))
    }
}
