package com.paulolevill.listen.mobile.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.playlist.LocalPlaylistAvailability
import com.paulolevill.listen.mobile.data.playlist.MigrationItemSummary
import com.paulolevill.listen.mobile.data.playlist.MigrationPlaylistOutcome
import com.paulolevill.listen.mobile.data.playlist.MigrationRunSummary
import com.paulolevill.listen.mobile.data.playlist.PlaylistMigrationUiState
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PlaylistMigrationSectionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun emptyAvailability_doesNotShowMigrationInvitation() {
        setSection(availability = LocalPlaylistAvailability.Empty)

        composeRule.onAllNodesWithText("Conhecer migração").assertCountEquals(0)
        composeRule.onAllNodesWithText("Leve suas playlists para sua conta").assertCountEquals(0)
    }

    @Test
    fun unavailableAvailability_isNotPresentedAsZero() {
        var retries = 0
        setSection(
            availability = LocalPlaylistAvailability.Unavailable,
            onRefresh = { retries++ }
        )

        composeRule.onNodeWithText("A quantidade ainda é desconhecida. Você pode tentar novamente.")
            .assertIsDisplayed()
        composeRule.onAllNodesWithText("0 playlists").assertCountEquals(0)
        composeRule.onNodeWithText("Tentar novamente").performClick()
        composeRule.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun positiveAvailability_showsCountAndRequiresExplicitConfirmation() {
        var confirmations = 0
        var confirmedGeneration: Long? = null
        setSection(
            availability = LocalPlaylistAvailability.Available(3),
            onConfirm = { _, generation ->
                confirmations++
                confirmedGeneration = generation
                true
            }
        )

        composeRule.onNodeWithText("3 playlists disponíveis para copiar.").assertIsDisplayed()
        composeRule.onNodeWithText("Conhecer migração").performClick()
        composeRule.onNodeWithText("Copiar playlists?").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(0, confirmations) }

        composeRule.onNodeWithText("Confirmar cópia").performClick()
        composeRule.runOnIdle {
            assertEquals(1, confirmations)
            assertEquals(10L, confirmedGeneration)
        }
        composeRule.onNodeWithText("Conhecer migração").assertIsNotEnabled()
    }

    @Test
    fun changingAccount_dismissesConfirmationAndInvalidatesDecision() {
        var generation by mutableStateOf<Long?>(10L)
        var currentSession by mutableStateOf(session("u1", "Paulo"))
        var confirmations = 0
        setSection(
            availability = LocalPlaylistAvailability.Available(1),
            authenticatedSession = { currentSession },
            currentSessionGeneration = { generation },
            onConfirm = { _, _ -> confirmations++; true }
        )

        composeRule.onNodeWithText("Conhecer migração").performClick()
        composeRule.onNodeWithText("Copiar playlists?").assertIsDisplayed()
        composeRule.runOnIdle {
            currentSession = session("u2", "Outra conta")
            generation = 11L
        }
        composeRule.waitUntil(2_000L) {
            composeRule.onAllNodesWithText("Copiar playlists?").fetchSemanticsNodes().isEmpty()
        }
        composeRule.runOnIdle { assertEquals(0, confirmations) }
    }

    @Test
    fun changingSessionGenerationForSameAccount_dismissesConfirmation() {
        var generation by mutableStateOf<Long?>(10L)
        var confirmations = 0
        setSection(
            availability = LocalPlaylistAvailability.Available(1),
            currentSessionGeneration = { generation },
            onConfirm = { _, _ -> confirmations++; true }
        )
        composeRule.onNodeWithText("Conhecer migração").performClick()
        composeRule.onNodeWithText("Copiar playlists?").assertIsDisplayed()
        composeRule.runOnIdle { generation = 11L }
        composeRule.waitUntil(2_000L) {
            composeRule.onAllNodesWithText("Copiar playlists?").fetchSemanticsNodes().isEmpty()
        }
        composeRule.runOnIdle { assertEquals(0, confirmations) }
    }

    @Test
    fun unauthenticatedProfile_doesNotShowMigrationInvitation() {
        setSection(
            availability = LocalPlaylistAvailability.Available(1),
            authenticatedSession = { null }
        )
        composeRule.onAllNodesWithText("Conhecer migração").assertCountEquals(0)
    }

    @Test
    fun activeState_disablesMigrationActionsAndFailureIsNotSuccess() {
        setSection(
            state = PlaylistMigrationUiState.InProgress,
            availability = LocalPlaylistAvailability.Available(1)
        )
        composeRule.onNodeWithText("Migração em andamento").assertIsDisplayed()
        composeRule.onAllNodesWithText("Migração concluída").assertCountEquals(0)
        composeRule.onAllNodesWithText("Conhecer migração").assertCountEquals(0)
    }

    @Test
    fun failedStateIsNotPresentedAsSuccess() {
        setSection(
            state = PlaylistMigrationUiState.Failed(
                com.paulolevill.listen.mobile.data.playlist.MigrationFailureReason.HTTP_ERROR
            )
        )
        composeRule.onNodeWithText("Não foi possível concluir a migração").assertIsDisplayed()
        composeRule.onAllNodesWithText("Migração concluída").assertCountEquals(0)
    }

    @Test
    fun ambiguityOffersReconcileAndSkipConfirmationOnly() {
        var reconciliations = 0
        var skips = 0
        setSection(
            state = PlaylistMigrationUiState.AwaitingAmbiguity(ambiguousSummary()),
            availability = LocalPlaylistAvailability.Available(1),
            onReconcile = { reconciliations++; false },
            onSkip = { skips++; true }
        )

        composeRule.onNodeWithText("Verificar novamente").performClick()
        composeRule.runOnIdle { assertEquals(1, reconciliations) }
        composeRule.onNodeWithText("Ignorar").performClick()
        composeRule.onNodeWithText("Ignorar este item?").assertIsDisplayed()
        composeRule.onNodeWithText("Ignorar item").performClick()
        composeRule.runOnIdle { assertEquals(1, skips) }
    }

    private fun setSection(
        state: PlaylistMigrationUiState = PlaylistMigrationUiState.Available,
        availability: LocalPlaylistAvailability = LocalPlaylistAvailability.Available(1),
        authenticatedSession: () -> AuthUiState.LoggedIn? = { session("u1", "Paulo") },
        currentSessionGeneration: () -> Long? = { 10L },
        onRefresh: () -> Unit = {},
        onConfirm: (AuthUiState.LoggedIn, Long) -> Boolean = { _, _ -> true },
        onReconcile: (String) -> Boolean = { true },
        onSkip: (String) -> Boolean = { true }
    ) {
        composeRule.setContent {
            PlaylistMigrationSection(
                authenticatedSession = authenticatedSession(),
                availability = availability,
                migrationState = state,
                onRefreshAvailability = onRefresh,
                onConfirmMigration = onConfirm,
                onResumeMigration = { true },
                onReconcileAmbiguous = onReconcile,
                onSkipAmbiguous = onSkip,
                currentSessionGeneration = currentSessionGeneration
            )
        }
    }

    private fun session(id: String, name: String) = AuthUiState.LoggedIn(
        UserProfileResponse(id = id, name = name, displayName = name)
    )

    private fun ambiguousSummary() = MigrationRunSummary(
        totalCount = 1,
        pendingCount = 0,
        migratedCount = 0,
        rejectedCount = 0,
        skippedCount = 0,
        ambiguousCount = 1,
        items = listOf(
            MigrationItemSummary(
                localId = "local-1",
                name = "Minha playlist",
                outcome = MigrationPlaylistOutcome.AMBIGUOUS
            )
        )
    )
}
