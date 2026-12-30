package com.paulolevill.listen.mobile.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paulolevill.listen.mobile.data.playlist.Playlist
import com.paulolevill.listen.mobile.data.playlist.PlaylistListUiState
import com.paulolevill.listen.mobile.ui.home.components.CategoryFilters
import coil3.compose.SubcomposeAsyncImage

private val LibraryBackground = Color(0xFF09090B)
private val LibrarySurface = Color(0xFF141416)
private val LibrarySurfaceHigh = Color(0xFF1C1C20)
private val LibraryCoverSurface = Color(0xFF28282B)
private val LibraryText = Color.White
private val LibraryMuted = Color(0xFFA1A1AA)

private val LibraryFilters = listOf(
    "Playlists",
    "Artistas",
    "Álbuns",
    "Músicas"
)

@Composable
fun LibraryScreen(
    playlistListState: PlaylistListUiState = PlaylistListUiState.Idle,
    onRetryPlaylists: () -> Unit = {},
    onPlaylistClick: (Playlist) -> Unit = {},
    onPlaylistCoverClick: ((Playlist) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf<String?>(null) }
    var selectedSort by remember { mutableStateOf("Recentes") }
    var isGridView by remember { mutableStateOf(false) }

    val playlists = (playlistListState as? PlaylistListUiState.Success)
        ?.playlists
        ?: emptyList()

    val density = LocalDensity.current
    val statusBarHeight = with(density) {
        WindowInsets.statusBars.getTop(this).toDp()
    }

    val visiblePlaylists = remember(playlists, selectedFilter, selectedSort) {
        if (selectedFilter == null || selectedFilter == "Playlists") {
            when (selectedSort) {
                "Alfabética" -> playlists.sortedBy { it.name.lowercase() }
                "Adicionados" -> playlists.sortedBy { it.createdAt }
                else -> playlists.sortedByDescending { it.createdAt }
            }
        } else {
            emptyList()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LibraryBackground)
    ) {
        // Topbar (inalterada)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = -statusBarHeight)
                .background(LibrarySurface)
                .padding(top = statusBarHeight)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 20.dp,
                        end = 20.dp,
                        top = 8.dp,
                        bottom = 12.dp
                    )
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Sua biblioteca",
                    color = LibraryText,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(LibrarySurfaceHigh)
                            .clickable { },
                        contentAlignment = Alignment.Center
                    ) {
                        LibrarySearchIcon()
                    }

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(LibrarySurfaceHigh)
                            .clickable { },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+",
                            color = LibraryText,
                            fontSize = 27.sp,
                            fontWeight = FontWeight.Light
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .offset(y = (-12).dp)
        ) {
            // Filtros
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = (-12).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedVisibility(
                    visible = selectedFilter != null,
                    enter = fadeIn(
                        animationSpec = tween(durationMillis = 200)
                    ) + expandHorizontally(
                        expandFrom = Alignment.Start,
                        animationSpec = tween(durationMillis = 250)
                    ),
                    exit = fadeOut(
                        animationSpec = tween(durationMillis = 150)
                    ) + shrinkHorizontally(
                        shrinkTowards = Alignment.Start,
                        animationSpec = tween(durationMillis = 200)
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable { selectedFilter = null },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "×",
                            color = LibraryMuted,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Light
                        )
                    }
                }

                CategoryFilters(
                    categories = LibraryFilters,
                    selectedCategory = selectedFilter.orEmpty(),
                    onCategorySelected = { category ->
                        selectedFilter = if (selectedFilter == category) {
                            null
                        } else {
                            category
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Ordenação e visualização
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            selectedSort = when (selectedSort) {
                                "Recentes" -> "Alfabética"
                                "Alfabética" -> "Adicionados"
                                else -> "Recentes"
                            }
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "↕",
                        color = LibraryText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Text(
                        text = selectedSort,
                        color = LibraryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Text(
                    text = if (isGridView) "☰" else "▦",
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { isGridView = !isGridView }
                        .padding(7.dp),
                    color = LibraryText,
                    fontSize = 19.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            when (playlistListState) {
                PlaylistListUiState.Idle,
                PlaylistListUiState.Loading -> LibraryLoadingState()

                is PlaylistListUiState.Error -> LibraryErrorState(
                    message = playlistListState.message,
                    onRetry = onRetryPlaylists
                )

                PlaylistListUiState.Empty -> LibraryEmptyState()

                is PlaylistListUiState.Success -> {
                    if (visiblePlaylists.isNotEmpty()) {
                        if (isGridView) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentPadding = PaddingValues(bottom = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                items(
                                    items = visiblePlaylists,
                                    key = { it.id }
                                ) { playlist ->
                                    PlaylistGridCard(
                                        playlist = playlist,
                                        onClick = { onPlaylistClick(playlist) },
                                        onCoverClick = if (playlist.isRemote && onPlaylistCoverClick != null) {
                                            { onPlaylistCoverClick(playlist) }
                                        } else {
                                            null
                                        }
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentPadding = PaddingValues(bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(
                                    items = visiblePlaylists,
                                    key = { it.id }
                                ) { playlist ->
                                    PlaylistRow(
                                        playlist = playlist,
                                        onClick = { onPlaylistClick(playlist) },
                                        onCoverClick = if (playlist.isRemote && onPlaylistCoverClick != null) {
                                            { onPlaylistCoverClick(playlist) }
                                        } else {
                                            null
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        LibraryEmptyState()
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistRow(
    playlist: Playlist,
    onClick: () -> Unit,
    onCoverClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PlaylistCoverBox(
            coverId = playlist.coverId,
            coverUrl = playlist.coverUrl,
            customCoverUrl = playlist.customCoverUrl,
            modifier = Modifier
                .size(64.dp)
                .then(
                    if (onCoverClick != null) Modifier.clickable(onClick = onCoverClick)
                    else Modifier
                ),
            iconSize = 26
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = playlist.name,
                color = LibraryText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "Playlist · Paulo Levi",
                color = LibraryMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PlaylistGridCard(
    playlist: Playlist,
    onClick: () -> Unit,
    onCoverClick: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        PlaylistCoverBox(
            coverId = playlist.coverId,
            coverUrl = playlist.coverUrl,
            customCoverUrl = playlist.customCoverUrl,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .then(
                    if (onCoverClick != null) Modifier.clickable(onClick = onCoverClick)
                    else Modifier
                ),
            iconSize = 42
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = playlist.name,
            color = LibraryText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = "Playlist · Paulo Levi",
            color = LibraryMuted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ColumnScope.LibraryLoadingState() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                color = LibraryText,
                strokeWidth = 2.dp
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Carregando suas playlists...",
                color = LibraryMuted,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun ColumnScope.LibraryEmptyState() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(LibrarySurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = LibraryMuted,
                    modifier = Modifier.size(30.dp)
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Sua biblioteca está vazia",
                color = LibraryText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(7.dp))

            Text(
                text = "Suas playlists, artistas e álbuns\naparecerão aqui.",
                color = LibraryMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ColumnScope.LibraryErrorState(
    message: String,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(LibrarySurface)
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Não foi possível carregar suas playlists",
                color = LibraryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(7.dp))

            Text(
                text = message,
                color = LibraryMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(LibrarySurfaceHigh)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Tentar novamente",
                    color = LibraryText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun PlaylistCoverBox(
    coverId: String?,
    coverUrl: String? = null,
    customCoverUrl: String? = null,
    modifier: Modifier = Modifier,
    iconSize: Int
) {
    val brush = remember(coverId) {
        when (coverId) {
            "sunset" -> Brush.linearGradient(
                listOf(Color(0xFFB45309), Color(0xFF7F1D1D))
            )
            "ocean" -> Brush.linearGradient(
                listOf(Color(0xFF0369A1), Color(0xFF172554))
            )
            "slate" -> Brush.linearGradient(
                listOf(Color(0xFF52525B), Color(0xFF18181B))
            )
            "violet" -> Brush.linearGradient(
                listOf(Color(0xFF7E22CE), Color(0xFF3B0764))
            )
            "rose" -> Brush.linearGradient(
                listOf(Color(0xFFBE185D), Color(0xFF500724))
            )
            else -> Brush.linearGradient(
                listOf(LibraryCoverSurface, LibrarySurfaceHigh)
            )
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
            .background(brush),
        contentAlignment = Alignment.Center
    ) {
        if (resolvedCoverUrl != null) {
            SubcomposeAsyncImage(
                model = resolvedCoverUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                loading = { LibraryCoverIcon(iconSize) },
                error = { LibraryCoverIcon(iconSize) }
            )
        } else {
            LibraryCoverIcon(iconSize)
        }
    }
}

@Composable
private fun LibraryCoverIcon(iconSize: Int) {
    Icon(
        imageVector = Icons.Default.MusicNote,
        contentDescription = null,
        tint = Color.White.copy(alpha = 0.85f),
        modifier = Modifier.size(iconSize.dp)
    )
}

@Composable
private fun LibrarySearchIcon() {
    Canvas(
        modifier = Modifier.size(20.dp)
    ) {
        val strokeWidth = 1.8.dp.toPx()

        drawCircle(
            color = LibraryText,
            radius = size.width * 0.29f,
            center = androidx.compose.ui.geometry.Offset(
                size.width * 0.42f,
                size.height * 0.42f
            ),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = strokeWidth
            )
        )

        drawLine(
            color = LibraryText,
            start = androidx.compose.ui.geometry.Offset(
                size.width * 0.63f,
                size.height * 0.63f
            ),
            end = androidx.compose.ui.geometry.Offset(
                size.width * 0.88f,
                size.height * 0.88f
            ),
            strokeWidth = strokeWidth,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
    }
}