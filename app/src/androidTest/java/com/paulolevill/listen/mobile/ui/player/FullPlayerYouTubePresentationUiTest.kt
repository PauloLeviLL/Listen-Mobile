package com.paulolevill.listen.mobile.ui.player

import android.view.View
import android.webkit.WebView
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.playback.PlaybackStatus
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackState
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackStatus
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FullPlayerYouTubePresentationUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun track(
        externalId: String = "track-ui-1",
        title: String = "Faixa YouTube",
        artworkUrl: String? = "https://img/cover.jpg"
    ) = YouTubeEmbedTrack(
        videoId = "dQw4w9WgXcQ",
        provider = "youtube",
        externalId = externalId,
        title = title,
        artist = "Artista YouTube",
        album = "Álbum YouTube",
        artworkUrl = artworkUrl,
        durationMs = 120_000L
    )

    @Test
    fun selectorStartsOnCoverTogglesAndKeepsPlaybackStateUntouched() {
        val currentTrack = track()
        val nextTrack = track(externalId = "track-ui-2", title = "Próxima Faixa")
        val currentItem = PlaybackQueueItem.YouTube(currentTrack)
        val nextItem = PlaybackQueueItem.YouTube(nextTrack)
        val uiState = mutableStateOf(
            YouTubeEmbedPlaybackState(
                track = currentTrack,
                status = YouTubeEmbedPlaybackStatus.PLAYING,
                positionMs = 45_000L,
                durationMs = 120_000L
            )
        )

        var playCalls = 0
        var pauseCalls = 0
        var seekCalls = 0
        var previousCalls = 0
        var nextCalls = 0
        var endSessionCalls = 0
        var playAtCalls = 0
        var toggleCalls = 0
        var closeCalls = 0

        composeRule.setContent {
            FullPlayerScreen(
                controller = null,
                onClose = { closeCalls++ },
                isYouTubeMode = true,
                youTubeTrack = currentTrack,
                youTubeState = uiState.value,
                youTubeView = null,
                onYouTubePlay = { playCalls++ },
                onYouTubePause = { pauseCalls++ },
                onYouTubeSeekTo = { seekCalls++ },
                onYouTubeEndSession = { endSessionCalls++ },
                globalQueue = listOf(currentItem, nextItem),
                globalCurrentIndex = 0,
                currentQueueItem = currentItem,
                playbackStatus = PlaybackStatus.PLAYING,
                globalIsPlaying = true,
                globalPositionMs = 45_000L,
                globalDurationMs = 120_000L,
                onPlayAt = { playAtCalls++ },
                onSkipPrevious = { previousCalls++ },
                onSkipNext = { nextCalls++ },
                onTogglePlayPause = { toggleCalls++ },
                onSeek = { seekCalls++ }
            )
        }

        composeRule.onNodeWithText("Capa").assertIsSelected()
        composeRule.onNodeWithText("Clipe").assertIsNotSelected()
        composeRule.onNodeWithText("Faixa YouTube").assertExists()
        composeRule.onNodeWithText("Artista YouTube").assertExists()
        composeRule.onNodeWithText("0:45").assertExists()
        composeRule.onNodeWithText("2:00").assertExists()
        composeRule.onNodeWithContentDescription("Capa de Faixa YouTube").assertExists()

        composeRule.onNodeWithText("Clipe").performClick()
        composeRule.onNodeWithText("Clipe").assertIsSelected()
        composeRule.onNodeWithText("Capa").assertIsNotSelected()
        composeRule.onNodeWithText("Faixa YouTube").assertExists()
        composeRule.onNodeWithText("0:45").assertExists()
        composeRule.onNodeWithContentDescription("Capa de Faixa YouTube").assertExists()

        // Atualização de progresso não reinicia a apresentação escolhida.
        uiState.value = uiState.value.copy(
            positionMs = 60_000L,
            status = YouTubeEmbedPlaybackStatus.PLAYING
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1:00").assertExists()
        composeRule.onNodeWithText("Clipe").assertIsSelected()
        composeRule.onNodeWithText("Faixa YouTube").assertExists()

        composeRule.onNodeWithText("Capa").performClick()
        composeRule.onNodeWithText("Capa").assertIsSelected()
        composeRule.onNodeWithText("Clipe").assertIsNotSelected()
        composeRule.onNodeWithText("1:00").assertExists()

        assertEquals(0, playCalls)
        assertEquals(0, pauseCalls)
        assertEquals(0, seekCalls)
        assertEquals(0, previousCalls)
        assertEquals(0, nextCalls)
        assertEquals(0, endSessionCalls)
        assertEquals(0, playAtCalls)
        assertEquals(0, toggleCalls)
        assertEquals(0, closeCalls)
    }

    @Test
    fun keepsSameVisibleWebViewAtMinimumSizeAcrossPresentations() {
        val currentTrack = track(artworkUrl = null)
        var createdView: WebView? = null

        composeRule.setContent {
            val context = LocalContext.current
            val webView = remember {
                WebView(context).also { createdView = it }
            }
            FullPlayerScreen(
                controller = null,
                onClose = {},
                isYouTubeMode = true,
                youTubeTrack = currentTrack,
                youTubeState = YouTubeEmbedPlaybackState(
                    track = currentTrack,
                    status = YouTubeEmbedPlaybackStatus.READY,
                    durationMs = 120_000L
                ),
                youTubeView = webView
            )
        }

        composeRule.waitForIdle()
        val webView = createdView
        assertNotNull(webView)
        webView ?: return
        val minPx = (200f * webView.resources.displayMetrics.density).toInt()

        assertWebViewVisibleAndLargeEnough(webView, minPx)

        composeRule.onNodeWithText("Clipe").performClick()
        composeRule.waitForIdle()
        assertSame(webView, createdView)
        assertWebViewVisibleAndLargeEnough(webView, minPx)

        composeRule.onNodeWithText("Capa").performClick()
        composeRule.waitForIdle()
        assertSame(webView, createdView)
        assertWebViewVisibleAndLargeEnough(webView, minPx)
    }

    private fun assertWebViewVisibleAndLargeEnough(webView: WebView, minPx: Int) {
        assertEquals(View.VISIBLE, webView.visibility)
        assertTrue(webView.isAttachedToWindow)
        assertTrue("Largura ${webView.width}px < ${minPx}px", webView.width >= minPx)
        assertTrue("Altura ${webView.height}px < ${minPx}px", webView.height >= minPx)
        assertNotNull(webView.parent)
    }
}
