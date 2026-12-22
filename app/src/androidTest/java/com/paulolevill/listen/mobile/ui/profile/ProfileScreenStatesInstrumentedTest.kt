package com.paulolevill.listen.mobile.ui.profile

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.playlist.PlaylistListUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

/**
 * Instrumented test dos estados do ProfileScreen dirigidos pelo mesmo
 * PlaylistListUiState da biblioteca (revisão complementar da C2).
 *
 * Run with:
 * .\gradlew.bat :app:connectedDebugAndroidTest --tests com.paulolevill.listen.mobile.ui.profile.ProfileScreenStatesInstrumentedTest
 *
 * Requires a connected device/emulator.
 */
@RunWith(AndroidJUnit4::class)
class ProfileScreenStatesInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun errorState_showsMessageAndRetry() {
        var retryClicked = false

        composeRule.setContent {
            ProfileScreen(
                playlistListState = PlaylistListUiState.Error(
                    "Sem conexão com a internet. Verifique sua conexão e tente novamente."
                ),
                onRetryPlaylists = { retryClicked = true },
                onPlaylistClick = {}
            )
        }

        composeRule.onNodeWithText(
            "Não foi possível carregar suas playlists"
        ).assertIsDisplayed()

        composeRule.onNodeWithText(
            "Sem conexão com a internet. Verifique sua conexão e tente novamente."
        ).assertIsDisplayed()

        composeRule.onNodeWithText("Tentar novamente").assertIsDisplayed()
        composeRule.onNodeWithText("Você ainda não tem playlists").assertDoesNotExist()

        composeRule.onNodeWithText("Tentar novamente").performClick()
        assertTrue(retryClicked)
    }

    @Test
    fun emptyState_showsEmptyOnly() {
        composeRule.setContent {
            ProfileScreen(
                playlistListState = PlaylistListUiState.Empty,
                onPlaylistClick = {}
            )
        }

        composeRule.onNodeWithText("Você ainda não tem playlists").assertIsDisplayed()
        composeRule.onNodeWithText("Tentar novamente").assertDoesNotExist()
    }

    @Test
    fun successWithEmptyList_showsEmptyOnly() {
        composeRule.setContent {
            ProfileScreen(
                playlistListState = PlaylistListUiState.Success(emptyList()),
                onPlaylistClick = {}
            )
        }

        composeRule.onNodeWithText("Você ainda não tem playlists").assertIsDisplayed()
        composeRule.onNodeWithText("Tentar novamente").assertDoesNotExist()
    }

    @Test
    fun loadingState_showsNeitherEmptyNorError() {
        composeRule.setContent {
            ProfileScreen(
                playlistListState = PlaylistListUiState.Loading,
                onPlaylistClick = {}
            )
        }

        composeRule.onNodeWithText("Você ainda não tem playlists").assertDoesNotExist()
        composeRule.onNodeWithText("Tentar novamente").assertDoesNotExist()
    }

    @Test
    fun successWithPlaylists_showsListAndViewAll() {
        composeRule.setContent {
            ProfileScreen(
                playlistListState = PlaylistListUiState.Success(
                    listOf(
                        Playlist(id = "p1", name = "Minha primeira", createdAt = 0L),
                        Playlist(id = "p2", name = "Segunda", createdAt = 0L)
                    )
                ),
                onPlaylistClick = {}
            )
        }

        composeRule.onNodeWithText("Minha primeira").assertIsDisplayed()
        composeRule.onNodeWithText("Segunda").assertIsDisplayed()
        composeRule.onNodeWithText("Ver todas as playlists").assertIsDisplayed()
        composeRule.onNodeWithText("Você ainda não tem playlists").assertDoesNotExist()
    }
}