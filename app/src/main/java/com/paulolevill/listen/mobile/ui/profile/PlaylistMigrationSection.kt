package com.paulolevill.listen.mobile.ui.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.playlist.LocalPlaylistAvailability
import com.paulolevill.listen.mobile.data.playlist.MigrationBlockReason
import com.paulolevill.listen.mobile.data.playlist.MigrationFailureReason
import com.paulolevill.listen.mobile.data.playlist.MigrationInterruptionReason
import com.paulolevill.listen.mobile.data.playlist.MigrationItemSummary
import com.paulolevill.listen.mobile.data.playlist.MigrationRunSummary
import com.paulolevill.listen.mobile.data.playlist.PlaylistMigrationUiState
import com.paulolevill.listen.mobile.ui.components.profileDisplayName
import kotlinx.coroutines.delay

private val MigrationCardBackground = Color(0xFF141416)
private val MigrationCardBorder = Color(0xFF3A3A3F)
private val MigrationText = Color.White
private val MigrationMuted = Color(0xFFA1A1AA)

@Composable
internal fun PlaylistMigrationSection(
    authenticatedSession: AuthUiState.LoggedIn?,
    availability: LocalPlaylistAvailability,
    migrationState: PlaylistMigrationUiState,
    onRefreshAvailability: () -> Unit,
    onConfirmMigration: (AuthUiState.LoggedIn, Long) -> Boolean,
    onResumeMigration: () -> Boolean,
    onReconcileAmbiguous: (String) -> Boolean,
    onSkipAmbiguous: (String) -> Boolean,
    currentSessionGeneration: () -> Long?,
    modifier: Modifier = Modifier
) {
    val session = authenticatedSession?.takeIf { it.user.id.isNotBlank() }
        ?: return
    if ((migrationState == PlaylistMigrationUiState.Available &&
            availability == LocalPlaylistAvailability.Empty) ||
        migrationState == PlaylistMigrationUiState.AwaitingAuthentication ||
        migrationState == PlaylistMigrationUiState.LoggedOut
    ) {
        return
    }
    var confirmSession by remember { mutableStateOf<AuthUiState.LoggedIn?>(null) }
    var confirmCount by remember { mutableStateOf(0) }
    var confirmGeneration by remember { mutableStateOf<Long?>(null) }
    var skipSession by remember { mutableStateOf<AuthUiState.LoggedIn?>(null) }
    var skipGeneration by remember { mutableStateOf<Long?>(null) }
    var skipItem by remember { mutableStateOf<MigrationItemSummary?>(null) }
    var actionPending by remember { mutableStateOf(false) }

    val operationActive = migrationState == PlaylistMigrationUiState.Preparing ||
        migrationState == PlaylistMigrationUiState.InProgress
    val actionsBlocked = operationActive || actionPending
    val latestSessionGeneration by rememberUpdatedState(currentSessionGeneration)

    LaunchedEffect(migrationState) {
        actionPending = false
    }

    LaunchedEffect(confirmSession, confirmGeneration, skipSession, skipGeneration) {
        val watchedGeneration = confirmGeneration ?: skipGeneration ?: return@LaunchedEffect
        while (confirmSession != null || skipSession != null) {
            if (latestSessionGeneration() != watchedGeneration) {
                confirmSession = null
                confirmGeneration = null
                skipSession = null
                skipGeneration = null
                skipItem = null
                break
            }
            delay(200L)
        }
    }

    SideEffect {
        if (confirmSession != null &&
            (confirmSession !== session ||
                migrationState != PlaylistMigrationUiState.Available ||
                availability !is LocalPlaylistAvailability.Available ||
                availability.count != confirmCount)
        ) {
            confirmSession = null
            confirmGeneration = null
        }
        if (skipSession != null &&
            (skipSession !== session || migrationState !is PlaylistMigrationUiState.AwaitingAmbiguity ||
                migrationState.ambiguousItems.none { it.localId == skipItem?.localId })
        ) {
            skipSession = null
            skipGeneration = null
            skipItem = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MigrationCardBackground)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (migrationState) {
            PlaylistMigrationUiState.Available -> when (availability) {
                LocalPlaylistAvailability.Checking -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MigrationText,
                            strokeWidth = 2.dp
                        )
                        Text("Verificando playlists locais…", color = MigrationMuted, fontSize = 13.sp)
                    }
                }

                LocalPlaylistAvailability.Unavailable -> {
                    MigrationTitle("Não foi possível verificar as playlists")
                    Text(
                        "A quantidade ainda é desconhecida. Você pode tentar novamente.",
                        color = MigrationMuted,
                        fontSize = 13.sp
                    )
                    MigrationAction("Tentar novamente", onClick = onRefreshAvailability)
                }

                LocalPlaylistAvailability.Empty -> Unit

                is LocalPlaylistAvailability.Available -> {
                    MigrationTitle("Leve suas playlists para sua conta")
                    Text(
                        playlistCount(availability.count) + " disponíveis para copiar.",
                        color = MigrationMuted,
                        fontSize = 13.sp
                    )
                    MigrationAction("Conhecer migração", onClick = {
                        if (!actionsBlocked) {
                            val generation = currentSessionGeneration()
                            if (generation != null) {
                                confirmCount = availability.count
                                confirmGeneration = generation
                                confirmSession = session
                            }
                        }
                    }, enabled = !actionsBlocked)
                }
            }

            PlaylistMigrationUiState.AwaitingAuthentication,
            PlaylistMigrationUiState.LoggedOut -> Unit

            PlaylistMigrationUiState.NothingToMigrate -> {
                MigrationTitle("Nenhuma playlist para migrar")
                MigrationBody("A verificação final não encontrou playlists locais disponíveis.")
            }

            PlaylistMigrationUiState.Preparing -> {
                MigrationTitle("Preparando a migração")
                MigrationBody("Estamos verificando os dados locais antes de iniciar.")
                ActiveIndicator()
            }

            PlaylistMigrationUiState.InProgress -> {
                MigrationTitle("Migração em andamento")
                MigrationBody("As playlists estão sendo copiadas para sua conta.")
                ActiveIndicator()
            }

            is PlaylistMigrationUiState.Completed -> {
                MigrationTitle("Migração concluída")
                migrationState.summary?.let { MigrationSummary(it) }
                    ?: MigrationBody("As playlists já foram migradas anteriormente.")
            }

            is PlaylistMigrationUiState.CompletedWithIssues -> {
                MigrationTitle("Migração concluída com problemas")
                MigrationSummary(migrationState.summary)
            }

            is PlaylistMigrationUiState.Interrupted -> {
                MigrationTitle("Migração interrompida")
                MigrationBody(interruptionMessage(migrationState.reason))
                migrationState.summary?.let { MigrationSummary(it) }
                MigrationAction(
                    label = "Retomar migração",
                    enabled = !actionsBlocked,
                    onClick = {
                        if (!actionsBlocked) {
                            actionPending = true
                            if (!onResumeMigration()) actionPending = false
                        }
                    }
                )
            }

            is PlaylistMigrationUiState.Failed -> {
                MigrationTitle("Não foi possível concluir a migração")
                MigrationBody(failureMessage(migrationState.reason))
            }

            is PlaylistMigrationUiState.AwaitingAmbiguity -> {
                MigrationTitle("Confirme alguns itens")
                MigrationBody("Não foi possível confirmar se estes itens já foram copiados.")
                MigrationSummary(migrationState.summary)
                migrationState.ambiguousItems.forEach { item ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.name, color = MigrationText, fontSize = 14.sp)
                        Text(
                            "Identificador local: ${item.localId}",
                            color = MigrationMuted,
                            fontSize = 12.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MigrationAction(
                                label = "Verificar novamente",
                                enabled = !actionsBlocked,
                                onClick = {
                                    if (!actionsBlocked) {
                                        actionPending = true
                                        if (!onReconcileAmbiguous(item.localId)) {
                                            actionPending = false
                                        }
                                    }
                                }
                            )
                            MigrationAction(
                                label = "Ignorar",
                                enabled = !actionsBlocked,
                                onClick = {
                                    if (!actionsBlocked) {
                                            val generation = currentSessionGeneration()
                                            if (generation != null) {
                                                skipItem = item
                                                skipSession = session
                                                skipGeneration = generation
                                            }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            is PlaylistMigrationUiState.Blocked -> {
                MigrationTitle("Migração bloqueada")
                MigrationBody(blockMessage(migrationState.reason))
            }

            PlaylistMigrationUiState.AccountMismatch -> {
                MigrationTitle("Migração vinculada a outra conta")
                MigrationBody("Entre na conta original para continuar este processo.")
            }

            PlaylistMigrationUiState.SessionChanged -> {
                MigrationTitle("Sessão alterada")
                MigrationBody("A migração foi encerrada para proteger os dados da conta.")
            }
        }
    }

    val pendingSession = confirmSession
    if (pendingSession != null) {
        AlertDialog(
            onDismissRequest = {
                confirmSession = null
                confirmGeneration = null
            },
            containerColor = MigrationCardBackground,
            title = {
                Text("Copiar playlists?", color = MigrationText, fontWeight = FontWeight.SemiBold)
            },
            text = {
                Text(
                    "${playlistCount(confirmCount)} serão copiadas para ${profileDisplayName(pendingSession.user)}. " +
                        "As playlists locais permanecerão neste dispositivo. A migração só começa depois da sua confirmação.",
                    color = MigrationMuted,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !actionsBlocked,
                    onClick = {
                        if (!actionsBlocked) {
                            val expectedGeneration = confirmGeneration
                            val sameSession = confirmSession === pendingSession &&
                                expectedGeneration?.let {
                                    currentSessionGeneration() == it
                                } == true
                            actionPending = true
                            confirmSession = null
                            confirmGeneration = null
                            val accepted = expectedGeneration
                                ?.takeIf { sameSession }
                                ?.let { onConfirmMigration(pendingSession, it) } == true
                            if (!accepted) {
                                actionPending = false
                            }
                        }
                    }
                ) {
                    Text("Confirmar cópia", color = MigrationText)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmSession = null
                    confirmGeneration = null
                }) {
                    Text("Voltar", color = MigrationMuted)
                }
            }
        )
    }

    val pendingSkip = skipItem
    if (pendingSkip != null && skipSession === session) {
        AlertDialog(
            onDismissRequest = {
                skipItem = null
                skipSession = null
                skipGeneration = null
            },
            containerColor = MigrationCardBackground,
            title = {
                Text("Ignorar este item?", color = MigrationText, fontWeight = FontWeight.SemiBold)
            },
            text = {
                Text(
                    "${pendingSkip.name} será marcado como ignorado no registro da migração. A playlist local permanecerá no dispositivo.",
                    color = MigrationMuted,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !actionsBlocked,
                    onClick = {
                        if (!actionsBlocked) {
                            actionPending = true
                            skipItem = null
                            skipSession = null
                            val sameSession = skipGeneration != null &&
                                currentSessionGeneration() == skipGeneration
                            skipGeneration = null
                            if (!sameSession || !onSkipAmbiguous(pendingSkip.localId)) {
                                actionPending = false
                            }
                        }
                    }
                ) {
                    Text("Ignorar item", color = MigrationText)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        skipItem = null
                        skipSession = null
                        skipGeneration = null
                    }
                ) {
                    Text("Cancelar", color = MigrationMuted)
                }
            }
        )
    }
}

@Composable
private fun MigrationTitle(text: String) {
    Text(text, color = MigrationText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun MigrationBody(text: String) {
    Text(text, color = MigrationMuted, fontSize = 13.sp, lineHeight = 19.sp)
}

@Composable
private fun MigrationAction(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        border = BorderStroke(1.dp, MigrationCardBorder),
        shape = RoundedCornerShape(50)
    ) {
        Text(label, color = MigrationText, fontSize = 12.sp)
    }
}

@Composable
private fun ActiveIndicator() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            color = MigrationText,
            strokeWidth = 2.dp
        )
    }
}

@Composable
private fun MigrationSummary(summary: MigrationRunSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            if (summary.pendingCount > 0) {
                "${summary.migratedCount} de ${summary.totalCount} copiadas · " +
                    "${summary.pendingCount} ainda não concluídas"
            } else {
                "${summary.migratedCount} de ${summary.totalCount} copiadas"
            },
            color = MigrationMuted,
            fontSize = 12.sp
        )
        if (summary.rejectedCount > 0 || summary.skippedCount > 0) {
            Text(
                "${summary.rejectedCount} falhas · ${summary.skippedCount} ignoradas",
                color = MigrationMuted,
                fontSize = 12.sp
            )
        }
    }
}

private fun playlistCount(count: Int): String =
    if (count == 1) "1 playlist" else "$count playlists"

private fun interruptionMessage(reason: MigrationInterruptionReason): String = when (reason) {
    MigrationInterruptionReason.NETWORK_FAILURE -> "A conexão foi interrompida. Você pode retomar a migração."
    MigrationInterruptionReason.UNCERTAIN_REMOTE_OUTCOME -> "O resultado de um item ficou incerto. A retomada verificará o estado antes de continuar."
    MigrationInterruptionReason.COVER_MIRROR_FAILED -> "Uma playlist foi copiada, mas sua capa não pôde ser atualizada."
    MigrationInterruptionReason.ITEM_REJECTED -> "Um ou mais itens foram recusados. Os itens restantes podem ser retomados."
    MigrationInterruptionReason.INCOMPLETE -> "A migração não terminou. Você pode retomar o processo."
}

private fun failureMessage(reason: MigrationFailureReason): String = when (reason) {
    MigrationFailureReason.AUTH_REJECTED -> "A conta não autorizou esta operação. Verifique sua sessão."
    MigrationFailureReason.INVALID_REQUEST -> "Os dados enviados não foram aceitos."
    MigrationFailureReason.INVALID_REMOTE_RESPONSE -> "O serviço retornou uma resposta inválida."
    MigrationFailureReason.HTTP_ERROR -> "O serviço não conseguiu concluir a solicitação."
    MigrationFailureReason.UNEXPECTED_FAILURE -> "Ocorreu um erro inesperado durante a migração."
}

private fun blockMessage(reason: MigrationBlockReason): String = when (reason) {
    MigrationBlockReason.JOURNAL_CORRUPTED -> "O registro da migração não pôde ser lido com segurança."
    MigrationBlockReason.BACKUP_INVALID -> "O backup local não pôde ser validado."
    MigrationBlockReason.SNAPSHOT_INVALID -> "A cópia de segurança local está incompleta."
    MigrationBlockReason.PERSISTENCE_UNAVAILABLE -> "Não foi possível salvar o progresso da migração."
    MigrationBlockReason.INVALID_STATE -> "O estado salvo da migração não é válido."
}
