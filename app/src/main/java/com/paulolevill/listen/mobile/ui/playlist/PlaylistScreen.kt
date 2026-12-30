
package com.paulolevill.listen.mobile.ui.playlist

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paulolevill.listen.mobile.data.likes.LikedTracksState
import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.playlist.PlaylistDetailUiState
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.ui.components.LikeHeartButton
import coil3.compose.AsyncImage
import com.paulolevill.listen.mobile.ui.components.rememberSizedImageRequest

private val PlaylistBackground = Color(0xFF141414)
private val PlaylistTopBarSurface = Color(0xFF141416)
private val PlaylistHeaderTint = Color(0xFF2B2B2B)
private val PlaylistSurface = Color(0xFF222222)
private val PlaylistPillSurface = Color(0xFF2C2C2E)
private val PlaylistBorder = Color(0xFF3A3A3D)
private val PlaylistSecondaryText = Color(0xFFB3B3B3)

private data class PlaylistCoverOption(
    val id: String,
    val name: String,
    val colors: List<Color>
)

private val playlistCoverOptions = listOf(
    PlaylistCoverOption(
        id = "default",
        name = "Padrão",
        colors = listOf(Color(0xFF3A3A3A), Color(0xFF1D1D1D))
    ),
    PlaylistCoverOption(
        id = "sunset",
        name = "Pôr do sol",
        colors = listOf(Color(0xFFB45309), Color(0xFF7F1D1D))
    ),
    PlaylistCoverOption(
        id = "ocean",
        name = "Oceano",
        colors = listOf(Color(0xFF0369A1), Color(0xFF172554))
    ),
    PlaylistCoverOption(
        id = "slate",
        name = "Grafite",
        colors = listOf(Color(0xFF52525B), Color(0xFF18181B))
    ),
    PlaylistCoverOption(
        id = "violet",
        name = "Violeta",
        colors = listOf(Color(0xFF7E22CE), Color(0xFF3B0764))
    ),
    PlaylistCoverOption(
        id = "rose",
        name = "Rosa",
        colors = listOf(Color(0xFFBE185D), Color(0xFF500724))
    )
)

@Composable
fun PlaylistScreen(
    playlist: Playlist,
    onBack: () -> Unit,
    onRename: (String) -> Unit,
    onCoverChange: (String?) -> Unit,
    onPickCoverClick: (() -> Unit)? = null,
    onShare: () -> Unit,
    onAddTracks: () -> Unit,
    onDelete: () -> Unit = {},
    detailState: PlaylistDetailUiState = PlaylistDetailUiState.Idle,
    onDetailRetry: () -> Unit = {},
    onTrackClick: (YouTubeCatalogTrack) -> Unit = {},
    likedTracksState: LikedTracksState = LikedTracksState(),
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)? = null,
    isReadOnly: Boolean = false,
    ownerName: String? = null,
    isShuffleEnabled: Boolean = false,
    onToggleShuffle: (() -> Unit)? = null,
    onPlaySequential: (() -> Unit)? = null,
    onPlayShuffle: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    var editedName by remember(playlist.id, playlist.name) {
        mutableStateOf(playlist.name)
    }

    val scrollState = rememberScrollState()
    val showCollapsedTitle by remember {
        derivedStateOf { scrollState.value > 110 }
    }

    val selectedCover = playlistCoverOptions.firstOrNull {
        it.id == playlist.coverId
    } ?: playlistCoverOptions.first()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(PlaylistBackground)
    ) {
        // TopBar alinhada às demais telas.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(PlaylistTopBarSurface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(
                        top = 8.dp,
                        bottom = 12.dp
                    )
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = "Voltar",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Text(
                    text = if (showCollapsedTitle) playlist.name else "",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Box {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable { showMenu = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Mais opções",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        modifier = Modifier.background(PlaylistSurface)
                    ) {
                        if (!isReadOnly) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Renomear playlist",
                                        color = Color.White
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    editedName = playlist.name
                                    showRenameDialog = true
                                }
                            )

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Alterar capa",
                                        color = Color.White
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onPickCoverClick?.invoke()
                                }
                            )
                        }

                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Compartilhar",
                                    color = Color.White
                                )
                            },
                            onClick = {
                                showMenu = false
                                onShare()
                            }
                        )

                        // C3: exclusão existe apenas no remoto (o
                        // repositório local não exclui — decisão C1).
                        if (playlist.isRemote && !isReadOnly) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Excluir playlist",
                                        color = Color.White
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    showDeleteDialog = true
                                }
                            )
                        }
                    }
                }
            }
        }

        // Conteúdo rolável da playlist.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                PlaylistHeaderTint,
                                Color(0xFF1B1B1B),
                                PlaylistBackground
                            )
                        )
                    )
                    .padding(
                        top = 18.dp,
                        start = 18.dp,
                        end = 18.dp,
                        bottom = 12.dp
                    )
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(134.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    Brush.linearGradient(selectedCover.colors)
                                )
                                .then(
                                    if (!isReadOnly) {
                                        Modifier.clickable { onPickCoverClick?.invoke() }
                                    } else {
                                        Modifier
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            val headerCoverUrl = resolvePlaylistCoverUrl(
                                coverId = playlist.coverId,
                                coverUrl = playlist.coverUrl,
                                customCoverUrl = playlist.customCoverUrl
                            )
                            val fallbackIcon = if (isReadOnly) Icons.Default.MusicNote else Icons.Default.Edit
                            val fallbackDesc = if (isReadOnly) "Sem capa" else "Alterar capa"
                            if (headerCoverUrl != null) {
                                Icon(
                                    imageVector = fallbackIcon,
                                    contentDescription = fallbackDesc,
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(38.dp)
                                )
                                AsyncImage(
                                    model = headerCoverUrl,
                                    contentDescription = "Capa da playlist ${playlist.name}",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Icon(
                                    imageVector = fallbackIcon,
                                    contentDescription = fallbackDesc,
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = playlist.name,
                                    color = Color.White,
                                    fontSize = 24.sp,
                                    lineHeight = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )

                                if (!isReadOnly) {
                                    Spacer(modifier = Modifier.width(8.dp))

                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = PlaylistPillSurface,
                                        border = BorderStroke(
                                            1.dp,
                                            PlaylistBorder
                                        )
                                    ) {
                                        Text(
                                            text = "Alterar",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clickable {
                                                    editedName = playlist.name
                                                    showRenameDialog = true
                                                }
                                                .padding(
                                                    horizontal = 14.dp,
                                                    vertical = 7.dp
                                                )
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF3A3A3D)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(6.dp))

                                val displayOwner = ownerName?.trim()?.takeIf { it.isNotEmpty() } ?: "Usuário"
                                val ownerInitial = displayOwner.firstOrNull()?.uppercaseChar()?.toString() ?: "U"

                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF2B2B2E)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = ownerInitial,
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                Text(
                                    text = displayOwner,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    val hasTracks = (detailState as? PlaylistDetailUiState.Success)
                        ?.tracks
                        ?.isNotEmpty() == true
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        !hasTracks -> Color(0xFF1C1C20)
                                        isShuffleEnabled -> Color.White.copy(alpha = 0.22f)
                                        else -> Color(0xFF232327)
                                    }
                                )
                                .clickable(enabled = hasTracks) {
                                    when {
                                        onPlayShuffle != null -> onPlayShuffle()
                                        onToggleShuffle != null -> onToggleShuffle()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shuffle,
                                contentDescription = "Reproduzir em ordem aleatória",
                                tint = when {
                                    !hasTracks -> PlaylistSecondaryText.copy(alpha = 0.45f)
                                    isShuffleEnabled -> Color.White
                                    else -> Color.White.copy(alpha = 0.9f)
                                },
                                modifier = Modifier.size(23.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (hasTracks) Color.White else Color.White.copy(alpha = 0.3f)
                                )
                                .clickable(enabled = hasTracks) {
                                    onPlaySequential?.invoke()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Reproduzir playlist",
                                tint = Color(0xFF121212),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
            ) {
                if (!isReadOnly) {
                    Spacer(modifier = Modifier.height(10.dp))

                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Button(
                            onClick = onAddTracks,
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(
                                horizontal = 24.dp,
                                vertical = 12.dp
                            ),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color(0xFF121212)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )

                            Spacer(modifier = Modifier.width(8.dp))

                            Text(
                                text = "Adicionar a esta playlist",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(28.dp))

                if (playlist.isRemote) {
                    RemotePlaylistTracksSection(
                        detailState = detailState,
                        onAddTracks = onAddTracks,
                        onRetry = onDetailRetry,
                        onTrackClick = onTrackClick,
                        likedTracksState = likedTracksState,
                        onToggleLike = onToggleLike
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Músicas recomendadas",
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Spacer(modifier = Modifier.weight(1f))

                        Text(
                            text = "0 na playlist",
                            color = PlaylistSecondaryText,
                            fontSize = 12.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    PlaylistTracksEmptyState(onAddTracks = onAddTracks)

                    Spacer(modifier = Modifier.height(40.dp))
                }
            }
        }
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = {
                showRenameDialog = false
            },
            containerColor = PlaylistSurface,
            title = {
                Text(
                    text = "Renomear playlist",
                    color = Color.White
                )
            },
            text = {
                OutlinedTextField(
                    value = editedName,
                    onValueChange = { editedName = it },
                    singleLine = true,
                    label = {
                        Text("Nome da playlist")
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val newName = editedName.trim()

                        if (newName.isNotEmpty()) {
                            onRename(newName)
                            showRenameDialog = false
                        }
                    }
                ) {
                    Text(
                        "Salvar",
                        color = Color.White
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRenameDialog = false
                    }
                ) {
                    Text(
                        "Cancelar",
                        color = PlaylistSecondaryText
                    )
                }
            }
        )
    }

    // C3: confirmação obrigatória antes da exclusão remota.
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = {
                showDeleteDialog = false
            },
            containerColor = PlaylistSurface,
            title = {
                Text(
                    text = "Excluir playlist",
                    color = Color.White
                )
            },
            text = {
                Text(
                    text = "A playlist \"${playlist.name}\" será excluída " +
                        "permanentemente. Esta ação não pode ser desfeita.",
                    color = PlaylistSecondaryText
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDelete()
                    }
                ) {
                    Text(
                        "Excluir",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                    }
                ) {
                    Text(
                        "Cancelar",
                        color = PlaylistSecondaryText
                    )
                }
            }
        )
    }
}

@Composable
private fun RemotePlaylistTracksSection(
    detailState: PlaylistDetailUiState,
    onAddTracks: () -> Unit,
    onRetry: () -> Unit,
    onTrackClick: (YouTubeCatalogTrack) -> Unit,
    likedTracksState: LikedTracksState,
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Músicas",
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.weight(1f))

        Text(
            text = if (detailState is PlaylistDetailUiState.Success) {
                "${detailState.tracks.size} na playlist"
            } else {
                ""
            },
            color = PlaylistSecondaryText,
            fontSize = 12.sp
        )
    }

    Spacer(modifier = Modifier.height(16.dp))

    when (detailState) {
        PlaylistDetailUiState.Idle,
        PlaylistDetailUiState.Loading -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                color = PlaylistSecondaryText,
                strokeWidth = 2.dp
            )
        }

        is PlaylistDetailUiState.Error -> Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(PlaylistSurface)
                .padding(horizontal = 18.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = detailState.message,
                color = PlaylistSecondaryText,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(14.dp))

            TextButton(onClick = onRetry) {
                Text(
                    text = "Tentar novamente",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        is PlaylistDetailUiState.Success -> {
            if (detailState.tracks.isEmpty()) {
                PlaylistTracksEmptyState(onAddTracks = onAddTracks)
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(PlaylistSurface)
                        .padding(vertical = 8.dp)
                ) {
                    detailState.tracks.forEach { track ->
                        PlaylistTrackRow(
                            track = track,
                            onClick = { onTrackClick(track) },
                            isLiked = likedTracksState.isLiked(track),
                            onToggleLike = onToggleLike?.let { callback -> { callback(track) } }
                        )
                    }
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(40.dp))
}

@Composable
private fun PlaylistTracksEmptyState(
    onAddTracks: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PlaylistSurface)
            .padding(
                horizontal = 18.dp,
                vertical = 24.dp
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color(0xFF2D2D30)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = PlaylistSecondaryText,
                modifier = Modifier.size(23.dp)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = "Sua playlist está começando",
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = "Adicione músicas para montar sua seleção.",
            color = PlaylistSecondaryText,
            fontSize = 12.sp
        )

        Spacer(modifier = Modifier.height(14.dp))

        TextButton(onClick = onAddTracks) {
            Text(
                text = "Encontrar músicas",
                color = Color.White,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

internal fun resolvePlaylistCoverUrl(
    coverId: String?,
    coverUrl: String?,
    customCoverUrl: String? = null
): String? {
    val resolvedCustom = customCoverUrl?.trim()?.takeIf { it.isNotEmpty() }
    if (resolvedCustom != null) return resolvedCustom

    val resolvedAuto = coverUrl?.trim()?.takeIf { it.isNotEmpty() }
    if (resolvedAuto != null) return resolvedAuto

    // Sem URLs remotas: retorna null para que a UI use o preset local (coverId) ou placeholder.
    return null
}

internal fun playlistTrackArtworkUrl(track: YouTubeCatalogTrack): String? =
    track.artworkUrl.trim().takeIf { it.isNotEmpty() }

@Composable
private fun PlaylistTrackRow(
    track: YouTubeCatalogTrack,
    onClick: () -> Unit,
    isLiked: Boolean,
    onToggleLike: (() -> Unit)?
) {
    val artworkModel = playlistTrackArtworkUrl(track)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF2D2D30)),
            contentAlignment = Alignment.Center
        ) {
            PlaylistTrackIcon()
            if (artworkModel != null) {
                AsyncImage(
                    model = rememberSizedImageRequest(artworkModel, 40.dp),
                    contentDescription = "Capa de ${track.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { "Música sem título" },
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = track.artist.ifBlank { "Artista desconhecido" },
                color = PlaylistSecondaryText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (onToggleLike != null) {
            LikeHeartButton(
                isLiked = isLiked,
                onClick = onToggleLike,
                inactiveTint = PlaylistSecondaryText
            )
        }
    }
}

@Composable
private fun PlaylistTrackIcon() {
    Icon(
        imageVector = Icons.Default.MusicNote,
        contentDescription = null,
        tint = PlaylistSecondaryText,
        modifier = Modifier.size(18.dp)
    )
}
