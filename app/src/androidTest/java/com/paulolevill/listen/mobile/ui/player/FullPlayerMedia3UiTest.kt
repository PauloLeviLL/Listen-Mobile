package com.paulolevill.listen.mobile.ui.player

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.paulolevill.listen.mobile.playback.PlaybackMediaItem
import com.paulolevill.listen.mobile.playback.PlaybackModality
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.playback.PlaybackStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FullPlayerMedia3UiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun media3Item(
        id: String = "t1",
        title: String = "Faixa Local",
        artworkUrl: String? = "https://img/cover.jpg"
    ) = PlaybackQueueItem.Media3(
        PlaybackMediaItem(
            mediaId = "local:$id",
            modality = PlaybackModality.LOCAL,
            sourceUri = "android.resource://com.paulolevill.listen.mobile/raw/sample_audio",
            title = title,
            artist = "Artista Local",
            artworkUri = artworkUrl,
            durationMs = 120_000L
        )
    )

    @Test
    fun displaysCoverMetadataProgressAndForwardsTransportControls() {
        val item = media3Item()
        var toggleCalls = 0
        var previousCalls = 0
        var nextCalls = 0

        composeRule.setContent {
            FullPlayerScreen(
                controller = null,
                onClose = {},
                currentQueueItem = item,
                globalQueue = listOf(item),
                globalCurrentIndex = 0,
                playbackStatus = PlaybackStatus.PLAYING,
                globalIsPlaying = true,
                globalPositionMs = 30_000L,
                globalDurationMs = 120_000L,
                onSkipPrevious = { previousCalls++ },
                onSkipNext = { nextCalls++ },
                onTogglePlayPause = { toggleCalls++ }
            )
        }

        composeRule.onNodeWithContentDescription("Capa de Faixa Local").assertExists()
        composeRule.onNodeWithText("Faixa Local").assertExists()
        composeRule.onNodeWithText("Artista Local").assertExists()
        composeRule.onNodeWithText("0:30").assertExists()
        composeRule.onNodeWithText("2:00").assertExists()
        composeRule.onNodeWithText("Capa").assertDoesNotExist()
        composeRule.onNodeWithText("Clipe").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Pausar").assertIsEnabled().performClick()
        composeRule.onNodeWithContentDescription("Faixa anterior").performClick()
        composeRule.onNodeWithContentDescription("Próxima faixa").performClick()

        assertEquals(1, toggleCalls)
        assertEquals(1, previousCalls)
        assertEquals(1, nextCalls)
    }

    @Test
    fun usesFallbackWhenCoverIsAbsentAndQueueBackClosesQueueFirst() {
        val current = media3Item(id = "t1", title = "Sem Capa", artworkUrl = null)
        val queued = media3Item(id = "t2", title = "Outra Faixa")
        var playedIndex = -1
        var closeCalls = 0

        composeRule.setContent {
            FullPlayerScreen(
                controller = null,
                onClose = { closeCalls++ },
                currentQueueItem = current,
                globalQueue = listOf(current, queued),
                globalCurrentIndex = 0,
                playbackStatus = PlaybackStatus.READY,
                globalIsPlaying = false,
                globalPositionMs = 0L,
                globalDurationMs = 120_000L,
                onPlayAt = { playedIndex = it }
            )
        }

        composeRule.onNodeWithContentDescription("Capa de Sem Capa").assertDoesNotExist()
        composeRule.onNodeWithText("Sem Capa").assertExists()

        composeRule.onNodeWithContentDescription("Abrir fila").performClick()
        composeRule.onNodeWithText("Fila de reprodução").assertExists()
        composeRule.onNodeWithText("Outra Faixa").performClick()
        assertEquals(1, playedIndex)

        composeRule.onNodeWithContentDescription("Minimizar").performClick()
        composeRule.onNodeWithText("Fila de reprodução").assertDoesNotExist()
        assertEquals(0, closeCalls)

        composeRule.onNodeWithContentDescription("Minimizar").performClick()
        assertEquals(1, closeCalls)
    }
}
