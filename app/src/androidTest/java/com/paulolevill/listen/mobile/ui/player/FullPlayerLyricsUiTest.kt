package com.paulolevill.listen.mobile.ui.player

import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.paulolevill.listen.mobile.data.lyrics.LyricsUiState
import com.paulolevill.listen.mobile.data.remote.dto.LyricLineDto
import com.paulolevill.listen.mobile.playback.PlaybackMediaItem
import com.paulolevill.listen.mobile.playback.PlaybackModality
import com.paulolevill.listen.mobile.playback.PlaybackQueueItem
import com.paulolevill.listen.mobile.playback.PlaybackStatus
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackState
import com.paulolevill.listen.mobile.playback.YouTubeEmbedPlaybackStatus
import com.paulolevill.listen.mobile.playback.YouTubeEmbedTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FullPlayerLyricsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun media3Item() = PlaybackQueueItem.Media3(
        PlaybackMediaItem(
            mediaId = "track-1",
            modality = PlaybackModality.LICENSED_STREAM,
            sourceUri = "https://example.test/audio.mp3",
            title = "Faixa",
            artist = "Artista",
            durationMs = 120_000L
        )
    )

    private fun setMedia3Player(
        lyricsState: LyricsUiState,
        positionMs: Long = 0L,
        onRetry: () -> Unit = {},
        onSeek: (Long) -> Unit = {}
    ) {
        val item = media3Item()
        composeRule.setContent {
            FullPlayerScreen(
                controller = null,
                onClose = {},
                currentQueueItem = item,
                globalQueue = listOf(item),
                globalCurrentIndex = 0,
                playbackStatus = PlaybackStatus.PLAYING,
                globalIsPlaying = true,
                globalPositionMs = positionMs,
                globalDurationMs = 120_000L,
                onSeek = onSeek,
                lyricsState = lyricsState,
                onRetryLyrics = onRetry
            )
        }
    }

    @Test
    fun loadingStateShowsDiscreetProgressAndMessage() {
        setMedia3Player(LyricsUiState.Loading)

        composeRule.onNodeWithContentDescription("Carregando letras").assertExists()
        composeRule.onNodeWithText("Carregando letras…")
            .performScrollTo()
            .assertExists()
    }

    @Test
    fun syncedLyricsHighlightActiveLineAndOnlyTimestampedLinesSeek() {
        val lines = listOf(
            LyricLineDto(timeSeconds = 10.0, text = "Primeira"),
            LyricLineDto(timeSeconds = 20.0, text = "Segunda"),
            LyricLineDto(timeSeconds = 30.0, text = "Terceira"),
            LyricLineDto(timeSeconds = null, text = "Sem tempo"),
            LyricLineDto(timeSeconds = -1.0, text = "Negativa")
        )
        var seekedTo: Long? = null

        setMedia3Player(
            lyricsState = LyricsUiState.Loaded(
                found = true,
                synced = true,
                lines = lines
            ),
            positionMs = 21_000L,
            onSeek = { seekedTo = it }
        )

        composeRule.onNodeWithText("Primeira").assertIsNotSelected()
        composeRule.onNodeWithText("Segunda").assertIsSelected()
        composeRule.onNodeWithText("Terceira")
            .performScrollTo()
            .performClick()

        assertEquals(30_000L, seekedTo)

        composeRule.onNodeWithText("Sem tempo").assertHasNoClickAction()
        composeRule.onNodeWithText("Negativa").assertHasNoClickAction()
    }

    @Test
    fun simpleLyricsShowAllLinesWithoutHighlightOrSeek() {
        var seekedTo: Long? = null

        setMedia3Player(
            lyricsState = LyricsUiState.Loaded(
                found = true,
                synced = false,
                lines = listOf(
                    LyricLineDto(timeSeconds = 10.0, text = "Linha A"),
                    LyricLineDto(timeSeconds = null, text = "Linha B")
                )
            ),
            positionMs = 10_000L,
            onSeek = { seekedTo = it }
        )

        composeRule.onNodeWithText("Linha A")
            .assertIsNotSelected()
            .assertHasNoClickAction()
        composeRule.onNodeWithText("Linha B")
            .assertIsNotSelected()
            .assertHasNoClickAction()
        assertNull(seekedTo)
    }

    @Test
    fun unavailableStateShowsDiscreetMessageWithoutRetry() {
        setMedia3Player(LyricsUiState.Unavailable)

        composeRule.onNodeWithText("Letra indisponível para esta faixa")
            .performScrollTo()
            .assertExists()
        composeRule.onNodeWithText("Tentar novamente").assertDoesNotExist()
    }

    @Test
    fun errorStateShowsMessageAndRetryAction() {
        var retryCalls = 0

        setMedia3Player(
            lyricsState = LyricsUiState.Error("Falha ao carregar a letra"),
            onRetry = { retryCalls++ }
        )

        composeRule.onNodeWithText("Falha ao carregar a letra")
            .performScrollTo()
            .assertExists()
        composeRule.onNodeWithText("Tentar novamente")
            .performScrollTo()
            .performClick()

        assertEquals(1, retryCalls)
    }

    @Test
    fun youtubeModeForwardsLyricSeekToExistingYouTubeCallback() {
        val track = YouTubeEmbedTrack(
            videoId = "dQw4w9WgXcQ",
            provider = "youtube",
            externalId = "yt-1",
            title = "Faixa YouTube",
            artist = "Artista YouTube",
            album = null,
            artworkUrl = null,
            durationMs = 120_000L
        )
        val item = PlaybackQueueItem.YouTube(track)
        var youTubeSeekedTo: Long? = null
        var media3SeekedTo: Long? = null

        composeRule.setContent {
            FullPlayerScreen(
                controller = null,
                onClose = {},
                isYouTubeMode = true,
                youTubeTrack = track,
                youTubeState = YouTubeEmbedPlaybackState(
                    track = track,
                    status = YouTubeEmbedPlaybackStatus.PLAYING,
                    positionMs = 15_000L,
                    durationMs = 120_000L
                ),
                youTubeView = null,
                onYouTubeSeekTo = { youTubeSeekedTo = it },
                globalQueue = listOf(item),
                globalCurrentIndex = 0,
                currentQueueItem = item,
                playbackStatus = PlaybackStatus.PLAYING,
                globalIsPlaying = true,
                globalPositionMs = 15_000L,
                globalDurationMs = 120_000L,
                onSeek = { media3SeekedTo = it },
                lyricsState = LyricsUiState.Loaded(
                    found = true,
                    synced = true,
                    lines = listOf(
                        LyricLineDto(timeSeconds = 10.0, text = "Linha YouTube")
                    )
                )
            )
        }

        composeRule.onNodeWithText("Linha YouTube")
            .performScrollTo()
            .performClick()

        assertEquals(10_000L, youTubeSeekedTo)
        assertNull(media3SeekedTo)
    }
}
