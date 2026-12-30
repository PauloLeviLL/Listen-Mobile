package com.paulolevill.listen.mobile.ui.album

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.paulolevill.listen.mobile.data.likes.LikedTracksState
import com.paulolevill.listen.mobile.data.remote.AlbumUiState
import com.paulolevill.listen.mobile.data.remote.ApiResult
import com.paulolevill.listen.mobile.data.remote.CatalogAlbumRepository
import com.paulolevill.listen.mobile.data.remote.dto.AlbumTracklistResponse
import com.paulolevill.listen.mobile.data.remote.dto.RecommendedAlbumResponse
import com.paulolevill.listen.mobile.data.remote.dto.YouTubeCatalogTrack
import com.paulolevill.listen.mobile.data.remote.loadAlbumUiState
import com.paulolevill.listen.mobile.ui.components.LikeHeartButton
import com.paulolevill.listen.mobile.ui.theme.ListenBackground
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurface
import com.paulolevill.listen.mobile.ui.theme.ListenOnSurfaceVariant
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceContainer
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceHigh
import com.paulolevill.listen.mobile.ui.theme.ListenSurfaceLow

@Composable
fun AlbumScreen(
    album: RecommendedAlbumResponse,
    onBack: () -> Unit,
    onTrackClick: (YouTubeCatalogTrack) -> Unit = {},
    onPlayAlbum: (List<YouTubeCatalogTrack>) -> Unit = {},
    likedTracksState: LikedTracksState = LikedTracksState(),
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)? = null,
    isAlbumLiked: Boolean = false,
    onToggleAlbumLike: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val repository = remember { CatalogAlbumRepository() }
    var state by remember(album) {
        mutableStateOf<AlbumUiState>(AlbumUiState.Idle)
    }
    var retryNonce by remember(album) {
        mutableIntStateOf(0)
    }
    var loadedTracks by remember(album) {
        mutableStateOf<List<YouTubeCatalogTrack>>(album.tracks)
    }

    LaunchedEffect(album, retryNonce) {
        val source = albumTracklistSource(album)
        if (source == null) {
            if (album.tracksLoaded && album.tracks.isNotEmpty()) {
                state = AlbumUiState.Loaded(
                    AlbumTracklistResponse(
                        status = "complete",
                        expectedTracks = album.tracks.size,
                        tracks = album.tracks
                    )
                )
                loadedTracks = album.tracks
            } else if (!album.artist.isNullOrBlank() && !album.title.isNullOrBlank()) {
                state = AlbumUiState.Loading
                when (val result = repository.resolveAlbumTracks(album.artist, album.title)) {
                    is ApiResult.Success -> {
                        val tracklist = result.data
                        if (tracklist.tracks.isEmpty()) {
                            state = AlbumUiState.Empty
                        } else {
                            state = AlbumUiState.Loaded(tracklist)
                            loadedTracks = tracklist.tracks
                        }
                    }
                    else -> state = AlbumUiState.Error("Não foi possível carregar a tracklist.")
                }
            } else {
                state = AlbumUiState.Empty
            }
        } else {
            state = AlbumUiState.Loading
            val result = repository.loadAlbumUiState(
                provider = source.first,
                albumId = source.second,
                artist = album.artist,
                album = album.title
            )
            state = result
            loadedTracks = (result as? AlbumUiState.Loaded)?.tracklist?.tracks ?: emptyList()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ListenBackground)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ListenSurfaceHigh.copy(alpha = 0.72f),
                            ListenSurfaceLow.copy(alpha = 0.35f),
                            ListenBackground
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.statusBars)
        ) {
            AlbumTopBar(onBack = onBack)

            AlbumHeroHeader(album = album)

            Spacer(modifier = Modifier.height(16.dp))

            AlbumActionRow(
                album = album,
                tracks = loadedTracks,
                isAlbumLiked = isAlbumLiked,
                onToggleAlbumLike = onToggleAlbumLike,
                onPlayAlbum = onPlayAlbum
            )

            Spacer(modifier = Modifier.height(14.dp))

            when (val current = state) {
                AlbumUiState.Idle,
                AlbumUiState.Loading -> AlbumLoadingContent()

                is AlbumUiState.Error -> AlbumErrorContent(
                    message = current.message,
                    onRetry = { retryNonce++ }
                )

                AlbumUiState.Empty -> AlbumEmptyContent()

                is AlbumUiState.Loaded -> {
                    if (current.tracklist.status == "partial") {
                        AlbumPartialNotice()
                    }
                    AlbumTrackList(
                        tracks = current.tracklist.tracks,
                        onTrackClick = onTrackClick,
                        likedTracksState = likedTracksState,
                        onToggleLike = onToggleLike
                    )
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
private fun AlbumTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(ListenSurfaceContainer.copy(alpha = 0.72f))
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Voltar",
                tint = ListenOnSurface,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun AlbumHeroHeader(album: RecommendedAlbumResponse) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
    ) {
        Box(
            modifier = Modifier
                .size(236.dp)
                .align(Alignment.CenterHorizontally)
                .clip(RoundedCornerShape(4.dp))
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            val artworkModel = album.artworkUrl.trim().takeIf { it.isNotEmpty() }
            if (artworkModel != null) {
                SubcomposeAsyncImage(
                    model = artworkModel,
                    contentDescription = "Capa do álbum ${album.title}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text(
                    text = initials(album.title),
                    color = ListenOnSurfaceVariant,
                    fontSize = 48.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        Text(
            text = album.title.ifBlank { "Álbum sem título" },
            color = ListenOnSurface,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(ListenSurfaceContainer),
                contentAlignment = Alignment.Center
            ) {
                val artworkModel = album.artworkUrl.trim().takeIf { it.isNotEmpty() }
                if (artworkModel != null) {
                    SubcomposeAsyncImage(
                        model = artworkModel,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text(
                        text = initials(album.artist),
                        color = ListenOnSurfaceVariant,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = album.artist.ifBlank { "Artista desconhecido" },
                color = ListenOnSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        val metaText = buildAlbumMetaText(album)
        Text(
            text = metaText,
            color = ListenOnSurfaceVariant,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AlbumActionRow(
    album: RecommendedAlbumResponse,
    tracks: List<YouTubeCatalogTrack>,
    isAlbumLiked: Boolean,
    onToggleAlbumLike: (() -> Unit)?,
    onPlayAlbum: (List<YouTubeCatalogTrack>) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp, 46.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(ListenSurfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            val artworkModel = album.artworkUrl.trim().takeIf { it.isNotEmpty() }
            if (artworkModel != null) {
                SubcomposeAsyncImage(
                    model = artworkModel,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text(
                    text = initials(album.title),
                    color = ListenOnSurfaceVariant,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        if (onToggleAlbumLike != null) {
            LikeHeartButton(
                isLiked = isAlbumLiked,
                onClick = onToggleAlbumLike,
                inactiveTint = ListenOnSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        val canPlay = tracks.isNotEmpty()
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(
                    if (canPlay) ListenOnSurface else ListenSurfaceContainer
                )
                .clickable(enabled = canPlay) {
                    onPlayAlbum(tracks)
                },
            contentAlignment = Alignment.Center
        ) {
            PlayTriangleIcon(
                color = if (canPlay) ListenBackground else ListenOnSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun AlbumLoadingContent() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                color = ListenOnSurface,
                strokeWidth = 2.dp
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Carregando faixas...",
                color = ListenOnSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun AlbumErrorContent(
    message: String,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        AlbumMessageCard(
            title = "Não foi possível carregar as faixas",
            body = message,
            actionLabel = "Tentar novamente",
            onAction = onRetry
        )
    }
}

@Composable
private fun AlbumEmptyContent() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Nenhuma faixa disponível",
                color = ListenOnSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Não encontramos faixas para este álbum.",
                color = ListenOnSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun AlbumPartialNotice() {
    Text(
        text = "Algumas faixas podem estar indisponíveis.",
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 10.dp),
        color = ListenOnSurfaceVariant,
        fontSize = 11.sp
    )
}

@Composable
private fun AlbumTrackList(
    tracks: List<YouTubeCatalogTrack>,
    onTrackClick: (YouTubeCatalogTrack) -> Unit = {},
    likedTracksState: LikedTracksState = LikedTracksState(),
    onToggleLike: ((YouTubeCatalogTrack) -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tracks.forEachIndexed { index, track ->
            AlbumTrackRow(
                position = index + 1,
                track = track,
                onClick = { onTrackClick(track) },
                isLiked = likedTracksState.isLiked(track),
                onToggleLike = onToggleLike?.let { callback -> { callback(track) } }
            )
        }
    }
}

@Composable
private fun AlbumTrackRow(
    position: Int,
    track: YouTubeCatalogTrack,
    onClick: () -> Unit = {},
    isLiked: Boolean = false,
    onToggleLike: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title.ifBlank { "Faixa sem título" },
                color = ListenOnSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(3.dp))

            val subtitle = track.artist.ifBlank { "Artista desconhecido" }
            val duration = formatTrackDuration(track.durationSeconds)
            Text(
                text = if (duration != "--:--") "$subtitle • $duration" else subtitle,
                color = ListenOnSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (onToggleLike != null) {
            Spacer(modifier = Modifier.width(8.dp))
            LikeHeartButton(
                isLiked = isLiked,
                onClick = onToggleLike,
                iconSize = 19.dp,
                touchSize = 36.dp,
                inactiveTint = ListenOnSurfaceVariant
            )
        } else {
            Text(
                text = (track.trackNumber ?: position).toString(),
                color = ListenOnSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun PlayTriangleIcon(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.24f, size.height * 0.16f)
            lineTo(size.width * 0.86f, size.height * 0.50f)
            lineTo(size.width * 0.24f, size.height * 0.84f)
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
private fun AlbumMessageCard(
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ListenSurfaceLow)
            .padding(horizontal = 20.dp, vertical = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                color = ListenOnSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(7.dp))

            Text(
                text = body,
                color = ListenOnSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(ListenSurfaceHigh)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = actionLabel,
                    color = ListenOnSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

private fun buildAlbumMetaText(album: RecommendedAlbumResponse): String {
    val parts = mutableListOf<String>()
    val provider = album.sourceProvider?.trim().orEmpty()
    val typeLabel = if (provider.equals("single", ignoreCase = true)) "Single" else "Álbum"
    parts += typeLabel
    if (album.trackCount > 0) {
        parts += "${album.trackCount} faixas"
    }
    return parts.joinToString(" • ")
}

internal fun formatTrackDuration(seconds: Int): String {
    if (seconds <= 0) return "--:--"
    val minutes = seconds / 60
    val remainderSeconds = seconds % 60
    val paddedSeconds = if (remainderSeconds < 10) "0$remainderSeconds" else "$remainderSeconds"
    return "$minutes:$paddedSeconds"
}

internal fun albumTracklistSource(album: RecommendedAlbumResponse): Pair<String, String>? {
    val provider = album.sourceProvider?.trim()
    val albumId = album.sourceAlbumId?.trim()
    return if (provider.isNullOrEmpty() || albumId.isNullOrEmpty()) {
        null
    } else {
        provider to albumId
    }
}

private fun initials(label: String): String {
    return label.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "•" }
}