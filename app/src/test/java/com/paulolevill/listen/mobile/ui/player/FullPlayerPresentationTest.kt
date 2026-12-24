package com.paulolevill.listen.mobile.ui.player

import androidx.compose.ui.unit.dp
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FullPlayerPresentationTest {

    @Test
    fun coverArtworkUrlUsesProvidedArtworkAndTrimsWhitespace() {
        assertEquals("https://img/cover.jpg", resolveCoverArtworkUrl("https://img/cover.jpg"))
        assertEquals("https://img/cover.jpg", resolveCoverArtworkUrl("  https://img/cover.jpg  "))
    }

    @Test
    fun missingCoverArtworkFallsBackToNullModel() {
        assertNull(resolveCoverArtworkUrl(null))
        assertNull(resolveCoverArtworkUrl(""))
        assertNull(resolveCoverArtworkUrl("   "))
    }

    @Test
    fun youtubeLoadingStatusKeepsUnknownDurationMessage() {
        assertEquals(
            "Carregando vídeo…",
            formatYouTubeStatusText(YouTubeEmbedPlaybackStatus.LOADING, null)
        )
    }

    @Test
    fun initialPresentationIsCoverWithExpectedLabels() {
        assertEquals(PlayerMediaPresentation.COVER, initialMediaPresentation())
        assertEquals("Capa", PlayerMediaPresentation.COVER.label)
        assertEquals("Clipe", PlayerMediaPresentation.CLIP.label)
    }

    @Test
    fun preferredVideoUsesRecommendedSixteenByNineSize() {
        val sizing = calculateYouTubeMediaStageSizing(
            availableWidth = 480.dp,
            availableHeight = 800.dp
        )

        assertEquals(480f, sizing.videoWidth.value, 0.01f)
        assertEquals(270f, sizing.videoHeight.value, 0.01f)
    }

    @Test
    fun narrowViewportKeepsVideoAtMinimumDimensions() {
        val sizing = calculateYouTubeMediaStageSizing(
            availableWidth = 280.dp,
            availableHeight = 640.dp
        )

        assertTrue(sizing.videoWidth >= 200.dp)
        assertTrue(sizing.videoHeight >= 200.dp)
    }

    @Test
    fun largeViewportCapsCoverAndPreferredVideoWidth() {
        val sizing = calculateYouTubeMediaStageSizing(
            availableWidth = 800.dp,
            availableHeight = 1200.dp
        )

        assertEquals(440f, sizing.coverSize.value, 0.01f)
        assertEquals(480f, sizing.videoWidth.value, 0.01f)
        assertEquals(270f, sizing.videoHeight.value, 0.01f)
    }

    @Test
    fun shortViewportKeepsCoverAndVideoAtMinimumDimensions() {
        val sizing = calculateYouTubeMediaStageSizing(
            availableWidth = 320.dp,
            availableHeight = 300.dp
        )

        assertEquals(240f, sizing.coverSize.value, 0.01f)
        assertEquals(320f, sizing.videoWidth.value, 0.01f)
        assertEquals(200f, sizing.videoHeight.value, 0.01f)
    }
}
