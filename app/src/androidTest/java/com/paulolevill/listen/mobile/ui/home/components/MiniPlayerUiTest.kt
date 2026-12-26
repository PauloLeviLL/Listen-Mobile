package com.paulolevill.listen.mobile.ui.home.components

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MiniPlayerUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun queueMiniPlayerKeepsTransportControlsVisibleAndForwardsCommands() {
        val playing = mutableStateOf(true)
        var playPauseCalls = 0
        var previousCalls = 0
        var nextCalls = 0
        var cardCalls = 0

        composeRule.setContent {
            QueueMiniPlayer(
                title = "Faixa Local",
                artist = "Artista Local",
                artworkUri = null,
                isPlaying = playing.value,
                positionMs = 30_000L,
                durationMs = 120_000L,
                onPlayPause = { playPauseCalls++ },
                onClick = { cardCalls++ },
                onSkipPrevious = { previousCalls++ },
                onSkipNext = { nextCalls++ }
            )
        }

        composeRule.onNodeWithText("Faixa Local").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Faixa anterior")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithContentDescription("Pausar")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithContentDescription("Próxima faixa")
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, previousCalls)
        assertEquals(1, playPauseCalls)
        assertEquals(1, nextCalls)
        assertEquals(0, cardCalls)

        composeRule.runOnIdle {
            playing.value = false
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Pausar").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Reproduzir")
            .assertIsDisplayed()
            .performClick()

        assertEquals(2, playPauseCalls)
        assertEquals(0, cardCalls)
    }

    @Test
    fun youTubeMiniPlayerShowsTransportControlsAndForwardsCommands() {
        val playing = mutableStateOf(false)
        val track = YouTubeEmbedTrack(
            videoId = "dQw4w9WgXcQ",
            provider = "youtube",
            externalId = "yt-mini-1",
            title = "Faixa YouTube",
            artist = "Artista YouTube",
            album = "Álbum YouTube",
            artworkUrl = null,
            durationMs = 120_000L
        )
        var playPauseCalls = 0
        var previousCalls = 0
        var nextCalls = 0
        var cardCalls = 0

        composeRule.setContent {
            YouTubeMiniPlayer(
                track = track,
                onClick = { cardCalls++ },
                isPlaying = playing.value,
                onPlayPause = { playPauseCalls++ },
                onSkipPrevious = { previousCalls++ },
                onSkipNext = { nextCalls++ }
            )
        }

        composeRule.onNodeWithText("Faixa YouTube").assertIsDisplayed()
        composeRule.onNodeWithText("Artista YouTube").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Faixa anterior")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithContentDescription("Reproduzir")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithContentDescription("Próxima faixa")
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, previousCalls)
        assertEquals(1, playPauseCalls)
        assertEquals(1, nextCalls)
        assertEquals(0, cardCalls)

        composeRule.runOnIdle {
            playing.value = true
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Reproduzir").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Pausar")
            .assertIsDisplayed()
            .performClick()

        assertEquals(2, playPauseCalls)
        assertEquals(0, cardCalls)
    }
}
