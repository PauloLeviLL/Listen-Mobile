package com.paulolevill.listen.mobile.ui.playlist

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.paulolevill.listen.mobile.data.playlist.Playlist
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented test da ação de exclusão (C3) no PlaylistScreen:
 * a opção só aparece para playlists remotas e exige confirmação antes
 * de chamar [PlaylistScreen.onDelete].
 *
 * Run with:
 * .\gradlew.bat :app:connectedDebugAndroidTest --tests com.paulolevill.listen.mobile.ui.playlist.PlaylistScreenDeleteInstrumentedTest
 *
 * Requires a connected device/emulator.
 */
@RunWith(AndroidJUnit4::class)
class PlaylistScreenDeleteInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun remotePlaylist_showsDeleteOption_onlyAfterConfirmation() {
        var deleteClicked = false

        composeRule.setContent {
            PlaylistScreen(
                playlist = Playlist(
                    id = "p1",
                    name = "Remota",
                    createdAt = 0L,
                    isRemote = true
                ),
                onBack = {},
                onRename = {},
                onCoverChange = {},
                onShare = {},
                onAddTracks = {},
                onDelete = { deleteClicked = true }
            )
        }

        composeRule.onNodeWithContentDescription("Mais opções").performClick()
        composeRule.onNodeWithText("Excluir playlist").performClick()

        // Confirmação exibida; nada foi excluído ainda.
        composeRule.onNodeWithText(
            "Esta ação não pode ser desfeita.",
            substring = true
        ).assertIsDisplayed()
        assertFalse(deleteClicked)

        composeRule.onNodeWithText("Excluir").performClick()
        assertTrue(deleteClicked)
    }

    @Test
    fun remotePlaylist_cancelDoesNotDelete() {
        var deleteClicked = false

        composeRule.setContent {
            PlaylistScreen(
                playlist = Playlist(
                    id = "p1",
                    name = "Remota",
                    createdAt = 0L,
                    isRemote = true
                ),
                onBack = {},
                onRename = {},
                onCoverChange = {},
                onShare = {},
                onAddTracks = {},
                onDelete = { deleteClicked = true }
            )
        }

        composeRule.onNodeWithContentDescription("Mais opções").performClick()
        composeRule.onNodeWithText("Excluir playlist").performClick()
        composeRule.onNodeWithText("Cancelar").performClick()

        assertFalse(deleteClicked)
    }

    @Test
    fun localPlaylist_doesNotShowDeleteOption() {
        composeRule.setContent {
            PlaylistScreen(
                playlist = Playlist(
                    id = "p1",
                    name = "Local",
                    createdAt = 0L
                ),
                onBack = {},
                onRename = {},
                onCoverChange = {},
                onShare = {},
                onAddTracks = {}
            )
        }

        composeRule.onNodeWithContentDescription("Mais opções").performClick()

        composeRule.onNodeWithText("Renomear playlist").assertIsDisplayed()
        composeRule.onNodeWithText("Excluir playlist").assertDoesNotExist()
    }
}