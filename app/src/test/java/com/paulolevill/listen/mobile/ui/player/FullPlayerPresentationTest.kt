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
    fun preferredMainVideoUsesRecommendedSixteenByNineSize() {
        val sizing = calculateYouTubeMediaStageSizing(
            availableWidth = 480.dp,
            availableHeight = 800.dp
        )

        assertEquals(480f, sizing.mainVideoWidth.value, 0.01f)
        assertEquals(270f, sizing.mainVideoHeight.value, 0.01f)
    }

    @Test
    fun narrowViewportKeepsVideoAtMinimumDimensions() {
        val sizing = calculateYouTubeMediaStageSizing(
            availableWidth = 280.dp,
            availableHeight = 640.dp
        )

        assertTrue(sizing.mainVideoWidth >= 200.dp)
        assertTrue(sizing.mainVideoHeight >= 200.dp)
        assertTrue(sizing.secondaryVideoWidth >= 200.dp)
        assertTrue(sizing.secondaryVideoHeight >= 200.dp)
    }

    @Test
    fun coverPresentationKeepsCoverMainAndVideoVisibleWithoutOverlap() {
        val sizing = calculateYouTubeMediaStageSizing(
            availableWidth = 320.dp,
            availableHeight = 640.dp
        )
        val placement = calculateYouTubeMediaStagePlacement(
            presentation = PlayerMediaPresentation.COVER,
            sizing = sizing
        )

        assertTrue(placement.coverSize > sizing.secondaryVideoHeight)
        assertTrue(placement.coverTop + placement.coverSize <= placement.videoTop)
        assertEquals(
            placement.videoTop + placement.videoHeight,
            placement.totalHeight
        )
        assertTrue(placement.videoWidth >= 200.dp)
        assertTrue(placement.videoHeight >= 200.dp)
    }

    @Test
    fun clipPresentationKeepsVideoMainAndCoverSecondaryWithoutOverlap() {
        val sizing = calculateYouTubeMediaStageSizing(
            availableWidth = 320.dp,
            availableHeight = 640.dp
        )
        val placement = calculateYouTubeMediaStagePlacement(
            presentation = PlayerMediaPresentation.CLIP,
            sizing = sizing
        )

        assertEquals(0.dp, placement.videoTop)
        assertTrue(placement.videoTop + placement.videoHeight <= placement.coverTop)
        assertEquals(
            placement.coverTop + placement.coverSize,
            placement.totalHeight
        )
        assertTrue(placement.videoWidth >= 200.dp)
        assertTrue(placement.videoHeight >= 200.dp)
        assertTrue(placement.coverSize < placement.videoHeight)
    }
}
