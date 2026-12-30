package com.paulolevill.listen.mobile.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.playlist.PlaylistListUiState
import com.paulolevill.listen.mobile.data.playlist.LocalPlaylistAvailability
import com.paulolevill.listen.mobile.data.playlist.PlaylistMigrationController
import com.paulolevill.listen.mobile.data.playlist.PlaylistMigrationUiState
import com.paulolevill.listen.mobile.data.auth.AuthUiState
import com.paulolevill.listen.mobile.data.auth.AuthSession
import com.paulolevill.listen.mobile.data.remote.dto.UserProfileResponse
import com.paulolevill.listen.mobile.ui.components.UserAvatar
import com.paulolevill.listen.mobile.ui.components.profileDisplayName
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceHigh
import coil3.compose.SubcomposeAsyncImage

private val ProfileBackground = Color(0xFF0E0E0E)
private val ProfileSurface = Color(0xFF141416)
private val ProfileBorder = Color(0xFF3A3A3F)
private val ProfileMuted = Color(0xFFA1A1AA)
private val ProfileText = Color.White

@Composable
fun ProfileScreen(
    playlistListState: PlaylistListUiState = PlaylistListUiState.Idle,
    onRetryPlaylists: () -> Unit = {},
    onPlaylistClick: (Playlist) -> Unit,
    onEditClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onBack: () -> Unit = {},
    onViewAllPlaylists: () -> Unit = {},
    authUser: UserProfileResponse? = null,
    authenticatedSession: AuthUiState.LoggedIn? = null,
    migrationController: PlaylistMigrationController? = null,
    migrationState: PlaylistMigrationUiState = PlaylistMigrationUiState.AwaitingAuthentication,
    localPlaylistAvailability: LocalPlaylistAvailability = LocalPlaylistAvailability.Checking,
    modifier: Modifier = Modifier
) {
    var showEditNotice by remember { mutableStateOf(false) }
    var showMoreNotice by remember { mutableStateOf(false) }

    // Mesma fonte de estado da biblioteca (coordinator): sucesso não-vazio
    // lista; sucesso vazio e Empty mostram o estado vazio; Error mostra erro.
    val playlists = (playlistListState as? PlaylistListUiState.Success)
        ?.playlists
        ?: emptyList()

    LaunchedEffect(migrationController) {
        migrationController?.let { controller ->
            if (controller.localPlaylistAvailability.value != LocalPlaylistAvailability.Checking) {
                controller.refreshLocalPlaylistAvailability()
            }
        }
    }

    BackHandler(onBack = onBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ProfileBackground)
    ) {
        // Barra superior sólida (sem gradiente)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ProfileBackground)
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 6.dp)
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Voltar",
                    tint = ProfileText,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 8.dp,
                bottom = 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "profile_header") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Avatar + identidade real da sessão (sem estatísticas fictícias).
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        UserAvatar(
                            user = authUser,
                            size = 92.dp,
                            background = ListenSurfaceHigh,
                            initialFontSize = 32.sp,
                            iconTint = ProfileMuted,
                            iconSize = 44.dp,
                            contentDescription = "Avatar do usuário"
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = authUser?.let { profileDisplayName(it) } ?: "Sua conta",
                                color = ProfileText,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = profileSubtitle(authUser),
                                color = ProfileMuted,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // Editar + Configurações (redireciona) + Mais opções
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onEditClick()
                                showEditNotice = true
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color(0xFF6B6B72)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = ProfileText
                            ),
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 0.dp),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Text(
                                text = "Editar",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        IconButton(
                            onClick = onSettingsClick,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Configurações",
                                tint = ProfileText,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        IconButton(
                            onClick = { showMoreNotice = true },
                            modifier = Modifier.size(42.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Mais opções",
                                tint = ProfileText,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(26.dp))

                    // Cabeçalho de Playlists (sem botão Gerenciar)
                    Text(
                        text = "Playlists",
                        color = ProfileText,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(4.dp))
                }
            }

            if (migrationController != null) {
                item(key = "profile_playlist_migration") {
                    PlaylistMigrationSection(
                        authenticatedSession = authenticatedSession?.takeIf {
                            it.user.id == authUser?.id
                        },
                        availability = localPlaylistAvailability,
                        migrationState = migrationState,
                        onRefreshAvailability = migrationController::refreshLocalPlaylistAvailability,
                        onConfirmMigration = { session, expectedGeneration ->
                            val currentSession = AuthSession.state.value as? AuthUiState.LoggedIn
                            val currentSnapshot = AuthSession.captureSnapshot()
                            if (currentSession !== session ||
                                currentSnapshot == null ||
                                currentSnapshot.userId != session.user.id ||
                                currentSnapshot.sessionGeneration != expectedGeneration
                            ) {
                                false
                            } else {
                                migrationController.confirmMigration()
                            }
                        },
                        onResumeMigration = migrationController::resumeMigration,
                        onReconcileAmbiguous = migrationController::reconcileAmbiguous,
                        onSkipAmbiguous = migrationController::skipAmbiguous,
                        currentSessionGeneration = {
                            AuthSession.captureSnapshot()?.sessionGeneration
                        }
                    )
                }
            }

            when (playlistListState) {
                PlaylistListUiState.Idle,
                PlaylistListUiState.Loading -> item(key = "profile_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            color = ProfileText,
                            strokeWidth = 2.dp
                        )
                    }
                }

                is PlaylistListUiState.Error -> item(key = "profile_error") {
                    ProfileErrorState(
                        message = playlistListState.message,
                        onRetry = onRetryPlaylists
                    )
                }

                PlaylistListUiState.Empty -> item(key = "profile_empty_playlists") {
                    ProfilePlaylistsEmptyState()
                }

                is PlaylistListUiState.Success -> {
                    if (playlists.isNotEmpty()) {
                        items(
                            items = playlists,
                            key = { it.id }
                        ) { playlist ->
                            ProfilePlaylistItem(
                                playlist = playlist,
                                onClick = { onPlaylistClick(playlist) }
                            )
                        }

                        item(key = "profile_view_all") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp, bottom = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                OutlinedButton(
                                    onClick = onViewAllPlaylists,
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, Color(0xFF52525B)),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = ProfileText
                                    ),
                                    contentPadding = PaddingValues(horizontal = 26.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = "Ver todas as playlists",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    } else {
                        item(key = "profile_empty_playlists") {
                            ProfilePlaylistsEmptyState()
                        }
                    }
                }
            }
        }
    }

    if (showEditNotice) {
        AlertDialog(
            onDismissRequest = { showEditNotice = false },
            containerColor = ProfileSurface,
            title = {
                Text(
                    text = "Editar perfil",
                    color = ProfileText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                )
            },
            text = {
                Text(
                    text = "A edição de perfil ainda não está disponível. Suas informações e preferências são mantidas localmente no dispositivo.",
                    color = ProfileMuted,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showEditNotice = false }) {
                    Text(
                        text = "Entendido",
                        color = ProfileText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }

    if (showMoreNotice) {
        AlertDialog(
            onDismissRequest = { showMoreNotice = false },
            containerColor = ProfileSurface,
            title = {
                Text(
                    text = "Opções do perfil",
                    color = ProfileText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                )
            },
            text = {
                Text(
                    text = "Ações extras de compartilhamento e denúncia ainda não estão conectadas neste modo.",
                    color = ProfileMuted,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showMoreNotice = false }) {
                    Text(
                        text = "Fechar",
                        color = ProfileText,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }
}

/**
 * Subtítulo do cabeçalho: username real quando logado; convite neutro
 * quando deslogado (sem apresentar dados fictícios como conta real).
 */
private fun profileSubtitle(user: UserProfileResponse?): String =
    if (user != null) {
        user.username
            .takeIf { it.isNotBlank() }
            ?.let { "@$it" }
            ?: "Perfil Listen"
    } else {
        "Entre ou crie uma conta"
    }

@Composable
private fun ProfileErrorState(
    message: String,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ProfileSurface)
            .padding(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Não foi possível carregar suas playlists",
            color = ProfileText,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(7.dp))

        Text(
            text = message,
            color = ProfileMuted,
            fontSize = 12.sp,
            lineHeight = 18.sp
        )

        Spacer(modifier = Modifier.height(14.dp))

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(ListenSurfaceHigh)
                .clickable(onClick = onRetry)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = "Tentar novamente",
                color = ProfileText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ProfilePlaylistsEmptyState() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(ListenSurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = ProfileMuted,
                    modifier = Modifier.size(30.dp)
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Você ainda não tem playlists",
                color = ProfileText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(7.dp))

            Text(
                text = "Suas playlists aparecerão aqui.",
                color = ProfileMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ProfilePlaylistItem(
    playlist: Playlist,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ProfileCoverBox(
            coverId = playlist.coverId,
            coverUrl = playlist.coverUrl,
            customCoverUrl = playlist.customCoverUrl,
            modifier = Modifier.size(58.dp),
            iconSize = 24
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = playlist.name,
                color = ProfileText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "Playlist local",
                color = ProfileMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.Default.MoreVert,
            contentDescription = null,
            tint = ProfileMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ProfileCoverBox(
    coverId: String?,
    coverUrl: String? = null,
    customCoverUrl: String? = null,
    modifier: Modifier = Modifier,
    iconSize: Int
) {
    val solidColor = remember(coverId) {
        when (coverId) {
            "sunset" -> Color(0xFF4A2C1D)
            "ocean" -> Color(0xFF1B3347)
            "slate" -> Color(0xFF2B2B30)
            "violet" -> Color(0xFF342347)
            "rose" -> Color(0xFF472133)
            else -> Color(0xFF242428)
        }
    }

    val resolvedCoverUrl = com.paulolevill.listen.mobile.ui.playlist.resolvePlaylistCoverUrl(
        coverId = coverId,
        coverUrl = coverUrl,
        customCoverUrl = customCoverUrl
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(solidColor),
        contentAlignment = Alignment.Center
    ) {
        if (resolvedCoverUrl != null) {
            SubcomposeAsyncImage(
                model = resolvedCoverUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                loading = { ProfileCoverIcon(iconSize) },
                error = { ProfileCoverIcon(iconSize) }
            )
        } else {
            ProfileCoverIcon(iconSize)
        }
    }
}

@Composable
private fun ProfileCoverIcon(iconSize: Int) {
    Icon(
        imageVector = Icons.Default.MusicNote,
        contentDescription = null,
        tint = Color.White.copy(alpha = 0.85f),
        modifier = Modifier.size(iconSize.dp)
    )
}
