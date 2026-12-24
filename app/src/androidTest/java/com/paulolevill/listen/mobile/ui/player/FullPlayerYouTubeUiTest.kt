package com.paulolevill.listen.mobile.ui.player

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackError
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackErrorKind
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackState
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackStatus
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FullPlayerYouTubeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun displaysLoadingPlayingBlockedAndErrorStatesAndForwardsControls() {
        val track = YouTubeEmbedTrack(
            videoId = "dQw4w9WgXcQ",
            provider = "youtube",
            externalId = "track-ui-1",
            title = "Faixa YouTube",
            artist = "Artista YouTube",
            album = "Álbum YouTube",
            artworkUrl = null,
            durationMs = null
        )
        val uiState = mutableStateOf(
            YouTubeEmbedPlaybackState(
                track = track,
                status = YouTubeEmbedPlaybackStatus.LOADING,
                positionMs = 0L,
                durationMs = null
            )
        )
        var playCalls = 0
        var pauseCalls = 0
        var endSessionCalls = 0

        composeRule.setContent {
            FullPlayerScreen(
                controller = null,
                onClose = {},
                isYouTubeMode = true,
                youTubeTrack = track,
                youTubeState = uiState.value,
                youTubeView = null,
                onYouTubePlay = { playCalls++ },
                onYouTubePause = { pauseCalls++ },
                onYouTubeEndSession = { endSessionCalls++ }
            )
        }

        // Estado LOADING sem duração inventada
        composeRule.onNodeWithText("Faixa YouTube").assertExists()
        composeRule.onNodeWithText("Artista YouTube").assertExists()
        composeRule.onNodeWithText("Carregando vídeo…").assertExists()
        composeRule.onNodeWithText("--:--").assertExists()
        composeRule.onNodeWithContentDescription("Reproduzir").assertIsNotEnabled()

        // Estado READY -> permite play
        uiState.value = uiState.value.copy(
            status = YouTubeEmbedPlaybackStatus.READY,
            durationMs = 120_000L
        )
        composeRule.onNodeWithText("Pronto para reprodução").assertExists()
        composeRule.onNodeWithText("2:00").assertExists()
        composeRule.onNodeWithContentDescription("Reproduzir").assertIsEnabled().performClick()
        assertEquals(1, playCalls)

        // Estado PLAYING -> permite pause
        uiState.value = uiState.value.copy(
            status = YouTubeEmbedPlaybackStatus.PLAYING,
            positionMs = 30_000L
        )
        composeRule.onNodeWithText("Reproduzindo").assertExists()
        composeRule.onNodeWithText("0:30").assertExists()
        composeRule.onNodeWithContentDescription("Pausar").assertIsEnabled().performClick()
        assertEquals(1, pauseCalls)

        // Estado PROGRAMMATIC_PLAYBACK_BLOCKED
        uiState.value = uiState.value.copy(
            status = YouTubeEmbedPlaybackStatus.PROGRAMMATIC_PLAYBACK_BLOCKED,
            error = YouTubeEmbedPlaybackError(
                YouTubeEmbedPlaybackErrorKind.PROGRAMMATIC_PLAYBACK_BLOCKED
            )
        )
        composeRule.onNodeWithText("Reprodução automática bloqueada. Toque no player para iniciar")
            .assertExists()

        // Estado EMBED_DISABLED
        uiState.value = uiState.value.copy(
            status = YouTubeEmbedPlaybackStatus.EMBED_DISABLED,
            error = YouTubeEmbedPlaybackError(
                YouTubeEmbedPlaybackErrorKind.EMBED_DISABLED,
                playerCode = 101
            )
        )
        composeRule.onNodeWithText("Este vídeo não permite reprodução incorporada").assertExists()
        composeRule.onNodeWithContentDescription("Reproduzir").assertIsNotEnabled()

        // Encerrar sessão
        composeRule.onNodeWithContentDescription("Encerrar sessão do YouTube").performClick()
        assertEquals(1, endSessionCalls)
    }
}
